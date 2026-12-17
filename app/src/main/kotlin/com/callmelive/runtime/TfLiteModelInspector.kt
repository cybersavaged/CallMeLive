package com.callmelive.runtime

/**
 * Dependency-free reader for the TensorFlow Lite flatbuffer format, used to
 * validate the actual vendored model binaries (not mocks): schema version,
 * subgraph structure, tensor shapes, element types, quantization and operator
 * codes are all read directly from the serialized model.
 *
 * This is deliberately minimal: it implements only the subset of the
 * flatbuffer wire format used by the TFLite schema
 * (tensorflow/lite/schema/schema.fbs) — tables, vtables, vectors, strings and
 * scalars — with fixed, versioned field slot indices for the Model, SubGraph,
 * Tensor, Operator, OperatorCode and QuantizationParameters tables.
 *
 * Pure Kotlin (no Android APIs) so the same code validates models in JVM unit
 * tests (CI) and in an on-device self-check.
 */
object TfLiteModelInspector {

    /** TensorType enum values from the TFLite schema (byte-backed). */
    enum class ElementType(val id: Int) {
        FLOAT32(0),
        FLOAT16(1),
        INT32(2),
        UINT8(3),
        INT64(4),
        STRING(5),
        BOOL(6),
        INT16(7),
        COMPLEX64(8),
        INT8(9),
        FLOAT64(10),
        COMPLEX128(11),
        UINT64(12),
        RESOURCE(13),
        VARIANT(14),
        UINT32(15),
        UINT16(16),
        INT4(17),
        ;

        companion object {
            fun fromId(id: Int): ElementType = entries.firstOrNull { it.id == id }
                ?: throw IllegalArgumentException("Unknown TensorType id $id")
        }
    }

    data class TensorInfo(
        val shape: List<Int>,
        val elementType: ElementType,
        val bufferIndex: Int,
        val hasQuantization: Boolean,
    )

    data class OperatorInfo(
        val builtinCode: Int,
        val inputCount: Int,
        val outputCount: Int,
    )

    data class SubGraphInfo(
        val inputs: List<Int>,
        val outputs: List<Int>,
        val tensors: List<TensorInfo>,
        val operators: List<OperatorInfo>,
    )

    data class ModelInfo(
        val schemaVersion: Long,
        val subGraphs: List<SubGraphInfo>,
        val operatorCodes: List<Int>,
    ) {
        val primary: SubGraphInfo get() = subGraphs[0]
    }

    class InvalidModelException(message: String) : IllegalArgumentException(message)

    /** Parses a TFLite flatbuffer and returns its structural description. */
    fun inspect(model: ByteArray): ModelInfo {
        val reader = Reader(model)
        // TFLite files carry the "TFL3" (or earlier) identifier immediately
        // after the root uoffset (bytes 4..7).
        val magic = String(model, 4, 4, Charsets.US_ASCII)
        if (magic != "TFL3" && magic != "TFL2" && magic != "TFL1") {
            invalid("missing TFLite file identifier (found ${magic.map { c -> if (c.code in 32..126) c.toString() else "\\x" + c.code.toString(16) }})")
        }
        val root = reader.uIntAt(0)
        val version = reader.longField(root, slot = 0) ?: invalid("missing schema version")
        if (version <= 0 || version > 4) {
            invalid("unexpected schema version $version")
        }
        val operatorCodesVector = reader.vector(root, slot = 1)
            ?: invalid("model has no operator codes vector")
        val operatorCodeCount = reader.vectorLength(operatorCodesVector)
        val operatorCodes = (0 until operatorCodeCount).map { index ->
            val table = reader.vectorTableElement(operatorCodesVector, index = index)
            // OperatorCode { deprecated_builtin_code: byte (slot 0),
            //                custom_code: string (slot 1),
            //                version: int (slot 2),
            //                builtin_code: int (slot 3) }.
            val extended = reader.intField(table, slot = 3)
            if (extended != null && extended != 0) {
                extended
            } else {
                val deprecated = reader.byteField(table, slot = 0) ?: 0
                deprecated.toInt() and 0xFF
            }
        }
        val subGraphsVector = reader.vector(root, slot = 2) ?: invalid("model has no subgraphs")
        val subGraphCount = reader.vectorLength(subGraphsVector)
        if (subGraphCount == 0) invalid("model has no subgraphs")
        val subGraphs = (0 until subGraphCount).map { index ->
            val subGraph = reader.vectorTableElement(subGraphsVector, index = index)
            readSubGraph(reader, subGraph, operatorCodes)
        }
        return ModelInfo(
            schemaVersion = version,
            subGraphs = subGraphs,
            operatorCodes = operatorCodes,
        )
    }

    private fun readSubGraph(reader: Reader, subGraph: Int, operatorCodes: List<Int>): SubGraphInfo {
        val tensorsVector = reader.vector(subGraph, slot = 0)
        val tensors = if (tensorsVector == null) {
            emptyList()
        } else {
            (0 until reader.vectorLength(tensorsVector)).map { index ->
            val tensor = reader.vectorTableElement(tensorsVector, index = index)
            val shapeVector = reader.vector(tensor, slot = 0)
            val shape = if (shapeVector != null) {
                (0 until reader.vectorLength(shapeVector)).map { i ->
                    reader.intAt(reader.vectorElement(shapeVector, i, elementSize = 4)).toInt()
                }
            } else {
                emptyList()
            }
            // FlatBuffers omits scalar fields equal to the schema default:
            // a tensor with an absent type field is FLOAT32 (enum value 0),
            // and an absent buffer index is 0 (no constant data). Only a
            // vector/table field absence is meaningful here.
            val typeId = reader.byteField(tensor, slot = 1) ?: 0
            val bufferIndex = reader.longField(tensor, slot = 2)?.toInt() ?: 0
            val quantization = reader.tableField(tensor, slot = 4)
            val hasQuantization = quantization != null &&
                (reader.vector(quantization, slot = 2)?.let { reader.vectorLength(it) } ?: 0) > 0
            TensorInfo(
                shape = shape,
                elementType = ElementType.fromId(typeId.toInt() and 0xFF),
                bufferIndex = bufferIndex,
                hasQuantization = hasQuantization,
            )
            }
        }
        val inputs = readIntVector(reader, subGraph, slot = 1)
        val outputs = readIntVector(reader, subGraph, slot = 2)
        val operatorsVector = reader.vector(subGraph, slot = 3)
        val operatorCount = operatorsVector?.let { reader.vectorLength(it) } ?: 0
        val operatorInfos = (0 until operatorCount).map { index ->
            val operator = reader.vectorTableElement(operatorsVector!!, index = index)
            val opcodeIndex = reader.longField(operator, slot = 0)?.toInt() ?: 0
            OperatorInfo(
                builtinCode = operatorCodes.getOrElse(opcodeIndex) {
                    invalid("opcode index $opcodeIndex out of range")
                },
                inputCount = reader.vector(operator, slot = 1)?.let { reader.vectorLength(it) } ?: 0,
                outputCount = reader.vector(operator, slot = 2)?.let { reader.vectorLength(it) } ?: 0,
            )
        }
        return SubGraphInfo(
            inputs = inputs,
            outputs = outputs,
            tensors = tensors,
            operators = operatorInfos,
        )
    }

    private fun readIntVector(reader: Reader, table: Int, slot: Int): List<Int> {
        val vector = reader.vector(table, slot) ?: return emptyList()
        return (0 until reader.vectorLength(vector)).map { index ->
            reader.intAt(reader.vectorElement(vector, index, elementSize = 4)).toInt()
        }
    }

    private fun invalid(message: String): Nothing = throw InvalidModelException(message)

    /**
     * Minimal flatbuffer cursor. Positions are absolute byte offsets into
     * [bytes]. All integers are little-endian.
     */
    private class Reader(private val bytes: ByteArray) {

        fun intAt(position: Int): Int {
            require(position in 0..bytes.size - 4) { "int out of bounds: $position" }
            return (bytes[position].toInt() and 0xFF) or
                ((bytes[position + 1].toInt() and 0xFF) shl 8) or
                ((bytes[position + 2].toInt() and 0xFF) shl 16) or
                ((bytes[position + 3].toInt() and 0xFF) shl 24)
        }

        fun uIntAt(position: Int): Int = intAt(position) // offsets are non-negative uoffsets

        fun byteAt(position: Int): Int {
            require(position in bytes.indices) { "byte out of bounds: $position" }
            return bytes[position].toInt()
        }

        /** Absolute position of field [slot] in the table at [table], or null. */
        fun fieldPosition(table: Int, slot: Int): Int? {
            val soffset = intAt(table)
            val vtable = table - soffset
            val vtableSize = (byteAt(vtable) and 0xFF) or ((byteAt(vtable + 1) and 0xFF) shl 8)
            val entry = 4 + slot * 2
            if (entry >= vtableSize) return null
            val offset = (byteAt(vtable + entry) and 0xFF) or ((byteAt(vtable + entry + 1) and 0xFF) shl 8)
            if (offset == 0) return null
            return table + offset
        }

        fun byteField(table: Int, slot: Int): Int? =
            fieldPosition(table, slot)?.let { byteAt(it) }

        /** 32-bit scalar fields are used for uint and int schema fields. */
        fun longField(table: Int, slot: Int): Long? =
            fieldPosition(table, slot)?.let { intAt(it).toLong() and 0xFFFFFFFFL }

        fun intField(table: Int, slot: Int): Int? =
            fieldPosition(table, slot)?.let { intAt(it) }

        /** Follows a table-typed field (uoffset) to the target table. */
        fun tableField(table: Int, slot: Int): Int? =
            fieldPosition(table, slot)?.let { field -> field + uIntAt(field) }

        /** Follows a vector-typed field (uoffset) to the vector position. */
        fun vector(table: Int, slot: Int): Int? = tableField(table, slot)

        fun vectorLength(vector: Int): Int = intAt(vector)

        /** Absolute position of element [index] of a vector with elements of [elementSize] bytes. */
        fun vectorElement(vector: Int, index: Int, elementSize: Int): Int =
            vector + 4 + index * elementSize

        /** Absolute position of the table referenced by element [index] of a table-typed vector. */
        fun vectorTableElement(vector: Int, index: Int): Int {
            val slot = vectorElement(vector, index, elementSize = 4)
            return slot + uIntAt(slot)
        }
    }
}
