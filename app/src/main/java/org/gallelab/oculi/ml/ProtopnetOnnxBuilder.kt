package org.gallelab.oculi.ml

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Streaming ONNX (IR v7, opset 13) builder for the OCPH v2 ProtoPNet head:
 *   x [S, D] -> L2Norm(eps) -> Gemm(B=prototypes [N*K, D], transB=1) -> ReduceMax(axis=0)
 *            -> Reshape([N, K]) -> Mul(proto_weights) -> ReduceSum(axis=1) -> Add(bias) -> logits [N]
 *
 * Streams prototypes directly to disk with < 1 MB Java heap overhead so 4 GB devices never OOM.
 */
object ProtopnetOnnxBuilder {

    fun buildFromOcpFile(ocphFile: File, outFile: File): File {
        val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")
        outFile.parentFile?.mkdirs()
        DataInputStream(BufferedInputStream(FileInputStream(ocphFile), 64 * 1024)).use { dis ->
            val header = ByteArray(16)
            dis.readFully(header)
            val magic = String(header, 0, 4, Charsets.US_ASCII)
            require(magic == "OCPH") { "Invalid OCPH magic: $magic" }
            val hb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            hb.position(4)
            val version = hb.short.toInt() and 0xFFFF
            require(version == 2) { "Unsupported OCPH version: $version" }
            val numClasses = hb.short.toInt() and 0xFFFF
            val numPrototypes = hb.short.toInt() and 0xFFFF
            val dim = hb.short.toInt() and 0xFFFF
            val l2NormEps = hb.float

            val nk = numClasses * numPrototypes
            val protoWeightsBytes = ByteArray(nk * 4)
            dis.readFully(protoWeightsBytes)
            val biasBytes = ByteArray(numClasses * 4)
            dis.readFully(biasBytes)

            BufferedOutputStream(FileOutputStream(tmpFile), 64 * 1024).use { out ->
                writeModelStreaming(
                    numClasses = numClasses,
                    numPrototypes = numPrototypes,
                    dim = dim,
                    l2NormEps = l2NormEps,
                    protoWeightsLeBytes = protoWeightsBytes,
                    biasLeBytes = biasBytes,
                    prototypeRowCount = nk,
                    writePrototypeRowFp32Le = { rowBuf ->
                        val fp16Row = ByteArray(dim * 2)
                        dis.readFully(fp16Row)
                        val inBuf = ByteBuffer.wrap(fp16Row).order(ByteOrder.LITTLE_ENDIAN)
                        val outBuf = ByteBuffer.wrap(rowBuf).order(ByteOrder.LITTLE_ENDIAN)
                        for (j in 0 until dim) {
                            outBuf.putFloat(HalfFloat.toFloat(inBuf.short))
                        }
                    },
                    out = out,
                )
            }
        }
        if (outFile.exists()) outFile.delete()
        if (!tmpFile.renameTo(outFile)) {
            tmpFile.copyTo(outFile, overwrite = true)
            tmpFile.delete()
        }
        return outFile
    }

    fun buildToFile(head: ProtopnetHeadData, outFile: File): File {
        val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")
        outFile.parentFile?.mkdirs()
        BufferedOutputStream(FileOutputStream(tmpFile), 64 * 1024).use { out ->
            writeModelFromHead(head, out)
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
        writeModelFromHead(head, baos)
        return baos.toByteArray()
    }

    private fun writeModelFromHead(head: ProtopnetHeadData, out: OutputStream) {
        val nk = head.numClasses * head.numPrototypes
        var rowIndex = 0
        writeModelStreaming(
            numClasses = head.numClasses,
            numPrototypes = head.numPrototypes,
            dim = head.dim,
            l2NormEps = head.l2NormEps,
            protoWeightsLeBytes = floatArrayToLeBytes(head.protoWeights),
            biasLeBytes = floatArrayToLeBytes(head.bias),
            prototypeRowCount = nk,
            writePrototypeRowFp32Le = { rowBuf ->
                val base = rowIndex * head.dim
                val outBuf = ByteBuffer.wrap(rowBuf).order(ByteOrder.LITTLE_ENDIAN)
                for (j in 0 until head.dim) {
                    outBuf.putFloat(head.prototypes[base + j])
                }
                rowIndex++
            },
            out = out,
        )
    }

    private fun writeModelStreaming(
        numClasses: Int,
        numPrototypes: Int,
        dim: Int,
        l2NormEps: Float,
        protoWeightsLeBytes: ByteArray,
        biasLeBytes: ByteArray,
        prototypeRowCount: Int,
        writePrototypeRowFp32Le: (ByteArray) -> Unit,
        out: OutputStream,
    ) {
        val nk = numClasses * numPrototypes
        val epsBytes = floatArrayToLeBytes(floatArrayOf(l2NormEps))
        val zeroGemmCBytes = ByteArray(nk * 4) // zeros [N*K]
        val shapeNkBytes = longArrayToLeBytes(longArrayOf(numClasses.toLong(), numPrototypes.toLong()))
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
            encodeNode(
                "Gemm",
                listOf("x_norm", "prototypes", "zero_c"),
                listOf("sim"),
                "gemm",
                listOf(encodeIntAttr("transB", 1L)),
            ),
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

        val smallInitializers = listOf(
            encodeTensor("eps", 1, longArrayOf(1L), epsBytes),
            encodeTensor("zero_c", 1, longArrayOf(nk.toLong()), zeroGemmCBytes),
            encodeTensor("shape_nk", 7, longArrayOf(2L), shapeNkBytes),
            encodeTensor("axes_1", 7, longArrayOf(1L), axes1Bytes),
            encodeTensor("proto_weights", 1, longArrayOf(numClasses.toLong(), numPrototypes.toLong()), protoWeightsLeBytes),
            encodeTensor("bias", 1, longArrayOf(numClasses.toLong()), biasLeBytes),
        )

        // Precompute exact byte size of the large `prototypes` TensorProto [N*K, D]
        val protoRawSize = nk.toLong() * dim.toLong() * 4L
        val protoHeader = encodeMessage {
            writeVarintField(1, nk.toLong())
            writeVarintField(1, dim.toLong())
            writeVarintField(2, 1L) // FLOAT
            writeStringField(8, "prototypes")
        }
        val protoTensorTotalSize = protoHeader.size.toLong() +
            1L + varintSize(protoRawSize) + protoRawSize // tag 9 (0x4A) + len + raw_data

        val inputVi = encodeValueInfo("x", 1, listOf(Dim.Param("S"), Dim.Value(dim.toLong())))
        val outputVi = encodeValueInfo("logits", 1, listOf(Dim.Value(numClasses.toLong())))

        val graphPrefix = encodeMessage {
            for (node in nodes) writeBytesField(1, node)
            writeStringField(2, "ocph_v2")
            for (init in smallInitializers) writeBytesField(5, init)
        }
        val graphSuffix = encodeMessage {
            writeBytesField(11, inputVi)
            writeBytesField(12, outputVi)
        }
        val protoFieldOverhead = 1L + varintSize(protoTensorTotalSize) // tag 5 (0x2A) + len
        val graphTotalSize = graphPrefix.size.toLong() + protoFieldOverhead + protoTensorTotalSize + graphSuffix.size.toLong()

        val opsetBytes = encodeMessage {
            writeVarintField(2, 13L)
        }

        // Write ModelProto streamingly
        writeVarintField(out, 1, 7L)
        writeStringField(out, 2, "oculi")
        // Field 7: graph
        writeVarint(out, ((7 shl 3) or 2).toLong())
        writeVarint(out, graphTotalSize)
        out.write(graphPrefix)
        // Field 5 of GraphProto: prototypes TensorProto
        writeVarint(out, ((5 shl 3) or 2).toLong())
        writeVarint(out, protoTensorTotalSize)
        out.write(protoHeader)
        writeVarint(out, ((9 shl 3) or 2).toLong())
        writeVarint(out, protoRawSize)
        val rowBuf = ByteArray(dim * 4)
        for (r in 0 until prototypeRowCount) {
            writePrototypeRowFp32Le(rowBuf)
            out.write(rowBuf)
        }
        out.write(graphSuffix)
        // Field 8: opset_import
        writeBytesField(out, 8, opsetBytes)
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

    private fun varintSize(v: Long): Long {
        var x = v
        var count = 1L
        while ((x and 0x7FL.inv()) != 0L) {
            count++
            x = x ushr 7
        }
        return count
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
