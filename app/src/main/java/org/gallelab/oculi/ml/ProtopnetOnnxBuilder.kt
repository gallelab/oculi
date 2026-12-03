package org.gallelab.oculi.ml

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Builds a minimal ONNX (IR v7, opset 13) computation graph for the OCPH v2 ProtoPNet head:
 *   x [S, D] -> L2Norm(eps) -> MatMul(prototypes^T [D, N*K]) -> ReduceMax(axis=0)
 *            -> Reshape([N, K]) -> Mul(proto_weights) -> ReduceSum(axis=1) -> Add(bias) -> logits [N]
 *
 * Executing this graph via ONNX Runtime + XNNPACK replaces the ~1B-op scalar Kotlin loop
 * with multi-threaded SIMD GEMM while preserving < 1e-3 logit parity.
 */
object ProtopnetOnnxBuilder {

    fun buildToFile(head: ProtopnetHeadData, outFile: File): File {
        val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")
        outFile.parentFile?.mkdirs()
        BufferedOutputStream(FileOutputStream(tmpFile), 64 * 1024).use { out ->
            writeModel(head, out)
        }
        if (outFile.exists()) outFile.delete()
        if (!tmpFile.renameTo(outFile)) {
            tmpFile.copyTo(outFile, overwrite = true)
            tmpFile.delete()
        }
        return outFile
    }

    fun buildToBytes(head: ProtopnetHeadData): ByteArray {
        val baos = ByteArrayOutputStream()
        writeModel(head, baos)
        return baos.toByteArray()
    }

    private fun writeModel(head: ProtopnetHeadData, out: OutputStream) {
        val graphBytes = buildGraph(head)
        val opsetBytes = encodeMessage {
            writeVarintField(2, 13L) // version = 13
        }
        // ModelProto:
        // 1: ir_version = 7
        // 2: producer_name = "oculi"
        // 7: graph
        // 8: opset_import
        writeVarintField(out, 1, 7L)
        writeStringField(out, 2, "oculi")
        writeBytesField(out, 7, graphBytes)
        writeBytesField(out, 8, opsetBytes)
    }

    private fun buildGraph(head: ProtopnetHeadData): ByteArray {
        val n = head.numClasses
        val k = head.numPrototypes
        val d = head.dim
        val nk = n * k

        // Transpose prototypes [N*K, D] -> [D, N*K] in FP32 raw little-endian bytes
        val protoT = ByteArray(d * nk * 4)
        val protoBuf = ByteBuffer.wrap(protoT).order(ByteOrder.LITTLE_ENDIAN)
        for (j in 0 until d) {
            for (p in 0 until nk) {
                protoBuf.putFloat(head.prototypes[p * d + j])
            }
        }

        val epsBytes = floatArrayToLeBytes(floatArrayOf(head.l2NormEps))
        val protoWeightsBytes = floatArrayToLeBytes(head.protoWeights)
        val biasBytes = floatArrayToLeBytes(head.bias)
        val shapeNkBytes = longArrayToLeBytes(longArrayOf(n.toLong(), k.toLong()))
        val axes1Bytes = longArrayToLeBytes(longArrayOf(1L))

        val nodes = listOf(
            encodeNode("Mul", listOf("x", "x"), listOf("x_sq"), "sq"),
            encodeNode(
                "ReduceSum",
                listOf("x_sq", "axes_1"),
                listOf("sum_sq"),
                "sum_sq",
                listOf(encodeIntAttr("keepdims", 1L)),
            ),
            encodeNode("Sqrt", listOf("sum_sq"), listOf("norm"), "sqrt"),
            encodeNode("Add", listOf("norm", "eps"), listOf("denom"), "add_eps"),
            encodeNode("Div", listOf("x", "denom"), listOf("x_norm"), "div_norm"),
            encodeNode("MatMul", listOf("x_norm", "prototypes_t"), listOf("sim"), "matmul"),
            encodeNode(
                "ReduceMax",
                listOf("sim"),
                listOf("max_sim"),
                "reduce_max",
                listOf(
                    encodeIntsAttr("axes", longArrayOf(0L)),
                    encodeIntAttr("keepdims", 0L),
                ),
            ),
            encodeNode("Reshape", listOf("max_sim", "shape_nk"), listOf("max_sim_nk"), "reshape"),
            encodeNode("Mul", listOf("max_sim_nk", "proto_weights"), listOf("weighted"), "mul_w"),
            encodeNode(
                "ReduceSum",
                listOf("weighted", "axes_1"),
                listOf("sum_weighted"),
                "sum_w",
                listOf(encodeIntAttr("keepdims", 0L)),
            ),
            encodeNode("Add", listOf("sum_weighted", "bias"), listOf("logits"), "add_bias"),
        )

        val initializers = listOf(
            encodeTensor("eps", 1, longArrayOf(1L), epsBytes),
            encodeTensor("prototypes_t", 1, longArrayOf(d.toLong(), nk.toLong()), protoT),
            encodeTensor("shape_nk", 7, longArrayOf(2L), shapeNkBytes),
            encodeTensor("axes_1", 7, longArrayOf(1L), axes1Bytes),
            encodeTensor("proto_weights", 1, longArrayOf(n.toLong(), k.toLong()), protoWeightsBytes),
            encodeTensor("bias", 1, longArrayOf(n.toLong()), biasBytes),
        )

        val inputVi = encodeValueInfo("x", 1, listOf(Dim.Param("S"), Dim.Value(d.toLong())))
        val outputVi = encodeValueInfo("logits", 1, listOf(Dim.Value(n.toLong())))

        return encodeMessage {
            for (node in nodes) writeBytesField(1, node)
            writeStringField(2, "ocph_v2")
            for (init in initializers) writeBytesField(5, init)
            writeBytesField(11, inputVi)
            writeBytesField(12, outputVi)
        }
    }

    private sealed class Dim {
        data class Value(val v: Long) : Dim()
        data class Param(val p: String) : Dim()
    }

    private fun encodeValueInfo(name: String, elemType: Int, dims: List<Dim>): ByteArray {
        val shape = encodeMessage {
            for (dim in dims) {
                val dBytes = encodeMessage {
                    when (dim) {
                        is Dim.Value -> writeVarintField(1, dim.v)
                        is Dim.Param -> writeStringField(2, dim.p)
                    }
                }
                writeBytesField(1, dBytes)
            }
        }
        val tensorType = encodeMessage {
            writeVarintField(1, elemType.toLong())
            writeBytesField(2, shape)
        }
        val typeProto = encodeMessage {
            writeBytesField(1, tensorType)
        }
        return encodeMessage {
            writeStringField(1, name)
            writeBytesField(2, typeProto)
        }
    }

    private fun encodeTensor(name: String, dataType: Int, dims: LongArray, rawData: ByteArray): ByteArray =
        encodeMessage {
            for (dim in dims) writeVarintField(1, dim)
            writeVarintField(2, dataType.toLong())
            writeStringField(8, name)
            writeBytesField(9, rawData)
        }

    private fun encodeNode(
        opType: String,
        inputs: List<String>,
        outputs: List<String>,
        name: String,
        attrs: List<ByteArray> = emptyList(),
    ): ByteArray = encodeMessage {
        for (i in inputs) writeStringField(1, i)
        for (o in outputs) writeStringField(2, o)
        writeStringField(3, name)
        writeStringField(4, opType)
        for (a in attrs) writeBytesField(5, a)
    }

    private fun encodeIntAttr(name: String, value: Long): ByteArray = encodeMessage {
        writeStringField(1, name)
        writeVarintField(3, value)
        writeVarintField(20, 2L) // INT
    }

    private fun encodeIntsAttr(name: String, values: LongArray): ByteArray = encodeMessage {
        writeStringField(1, name)
        for (v in values) writeVarintField(8, v)
        writeVarintField(20, 7L) // INTS
    }

    private fun floatArrayToLeBytes(arr: FloatArray): ByteArray {
        val out = ByteArray(arr.size * 4)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (v in arr) buf.putFloat(v)
        return out
    }

    private fun longArrayToLeBytes(arr: LongArray): ByteArray {
        val out = ByteArray(arr.size * 8)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (v in arr) buf.putLong(v)
        return out
    }

    private inline fun encodeMessage(block: ProtoWriter.() -> Unit): ByteArray {
        val baos = ByteArrayOutputStream()
        ProtoWriter(baos).block()
        return baos.toByteArray()
    }

    private class ProtoWriter(private val out: OutputStream) {
        fun writeVarintField(field: Int, value: Long) = writeVarintField(out, field, value)
        fun writeStringField(field: Int, value: String) = writeStringField(out, field, value)
        fun writeBytesField(field: Int, value: ByteArray) = writeBytesField(out, field, value)
    }

    private fun writeVarintField(out: OutputStream, field: Int, value: Long) {
        writeVarint(out, ((field shl 3) or 0).toLong())
        writeVarint(out, value)
    }

    private fun writeStringField(out: OutputStream, field: Int, value: String) {
        writeBytesField(out, field, value.toByteArray(Charsets.UTF_8))
    }

    private fun writeBytesField(out: OutputStream, field: Int, value: ByteArray) {
        writeVarint(out, ((field shl 3) or 2).toLong())
        writeVarint(out, value.size.toLong())
        out.write(value)
    }

    private fun writeVarint(out: OutputStream, v: Long) {
        var x = v
        while (true) {
            if ((x and 0x7FL.inv()) == 0L) {
                out.write(x.toInt())
                return
            }
            out.write(((x.toInt() and 0x7F) or 0x80))
            x = x ushr 7
        }
    }
}
