package com.google.ar.core.examples.kotlin.helloar
import com.google.ar.core.Frame
import com.google.ar.core.Pose
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.max
class VolumeCalculator(
    private val areaLarguraM: Float = 0.30f,
    private val areaComprimentoM: Float = 0.30f,
    private val tamanhoCelulaM: Float = 0.02f
) {
    private val cols = (areaLarguraM / tamanhoCelulaM).toInt()
    private val rows = (areaComprimentoM / tamanhoCelulaM).toInt()
    private val gradeAlturas = FloatArray(cols * rows) { 0f }
    private var centroMesa: Pose? = null
    fun definirBaseDaMesa(poseToque: Pose) { centroMesa = poseToque; gradeAlturas.fill(0f) }
    fun resetar() { centroMesa = null; gradeAlturas.fill(0f) }
    fun estaAtivo(): Boolean = centroMesa != null
    fun processarFrame(frame: Frame): ResultadoMedicao? {
        val base = centroMesa ?: return null
        val camera = frame.camera
        val depthImage = try { frame.acquireDepthImage16Bits() } catch (e: Exception) { return null }
        depthImage.use { image ->
            val width = image.width
            val height = image.height
            val buffer = image.planes[0].buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val intrinsics = camera.imageIntrinsics
            val scaleX = width.toFloat() / intrinsics.imageDimensions[0]
            val scaleY = height.toFloat() / intrinsics.imageDimensions[1]
            val fx = intrinsics.focalLength[0] * scaleX
            val fy = intrinsics.focalLength[1] * scaleY
            val cx = intrinsics.principalPoint[0] * scaleX
            val cy = intrinsics.principalPoint[1] * scaleY
            val cameraPose = camera.pose
            val alturaMesaY = base.ty()
            val passoPixel = 2
            for (v in 0 until height step passoPixel) {
                for (u in 0 until width step passoPixel) {
                    val distanciaMm = buffer.get(v * width + u).toInt() and 0xFFFF
                    if (distanciaMm < 200 || distanciaMm > 2500) continue
                    val d = distanciaMm / 1000f
                    val xCam = (u - cx) * d / fx
                    val yCam = -(v - cy) * d / fy
                    val zCam = -d
                    val pontoMundo = cameraPose.transformPoint(floatArrayOf(xCam, yCam, zCam))
                    val relX = pontoMundo[0] - base.tx() + (areaLarguraM / 2f)
                    val relZ = pontoMundo[2] - base.tz() + (areaComprimentoM / 2f)
                    val alturaAcimaDaMesa = pontoMundo[1] - alturaMesaY
                    if (relX in 0f..areaLarguraM && relZ in 0f..areaComprimentoM && alturaAcimaDaMesa > 0.01f) {
                        val col = floor(relX / tamanhoCelulaM).toInt().coerceIn(0, cols - 1)
                        val row = floor(relZ / tamanhoCelulaM).toInt().coerceIn(0, rows - 1)
                        val idx = row * cols + col
                        gradeAlturas[idx] = max(gradeAlturas[idx], alturaAcimaDaMesa)
                    }
                }
            }
        }
        val areaCelulaM2 = tamanhoCelulaM * tamanhoCelulaM
        var volumeM3 = 0f
        var alturaMaxM = 0f
        var celulasPreenchidas = 0
        for (h in gradeAlturas) {
            if (h > 0.01f) { volumeM3 += h * areaCelulaM2; if (h > alturaMaxM) alturaMaxM = h; celulasPreenchidas++ }
        }
        return ResultadoMedicao(volumeLitros = volumeM3 * 1000f, alturaMaximaCm = alturaMaxM * 100f, coberturaPercentual = (celulasPreenchidas * 100) / gradeAlturas.size)
    }
}
data class ResultadoMedicao(val volumeLitros: Float, val alturaMaximaCm: Float, val coberturaPercentual: Int)
