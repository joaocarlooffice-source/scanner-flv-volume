package com.google.ar.core.examples.kotlin.helloar

import com.google.ar.core.Frame
import com.google.ar.core.Pose
import java.nio.ByteOrder
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.max

/**
 * Calcula o volume dos produtos sobre a banca a partir da imagem de profundidade
 * do ARCore (Depth API). V3: modo banca multi-view.
 *
 * A grade de alturas é dimensionada com as medidas reais da banca informadas no
 * app (comprimento x largura, em cm). Cada frame de profundidade — de qualquer
 * ponto de vista (de cima ou de lado) — é transformado para coordenadas do mundo
 * com cameraPose.transformPoint e projetado sobre o retângulo da banca; a altura
 * máxima por célula é mantida. Assim, andar em volta da banca filmando funde as
 * várias vistas em um único volume, estilo Polycam.
 *
 * Isto é fusão on-device de Depth + multi-view. Não há fotogrametria, nuvem de
 * pontos externa nem motor de reconstrução 3D: só a Depth API do ARCore.
 */
class VolumeCalculator(
    private var areaLarguraM: Float = 0.30f,
    private var areaComprimentoM: Float = 0.30f,
    private val tamanhoCelulaM: Float = 0.02f
) {
    private var cols = (areaLarguraM / tamanhoCelulaM).toInt()
    private var rows = (areaComprimentoM / tamanhoCelulaM).toInt()
    private var gradeAlturas = FloatArray(cols * rows) { 0f }
    private var centroMesa: Pose? = null
    // Azimutes já visitados ao redor da banca, em baldes de 10 graus (36 baldes = 360).
    private val azimutesVisitados = mutableSetOf<Int>()

    /** Modo banca (v3): define o centro e as dimensões reais da banca e limpa a grade. */
    fun definirBanca(poseCentro: Pose, comprimentoM: Float, larguraM: Float) {
        areaComprimentoM = comprimentoM.coerceIn(0.20f, 3.00f)
        areaLarguraM = larguraM.coerceIn(0.20f, 3.00f)
        cols = (areaLarguraM / tamanhoCelulaM).toInt().coerceIn(1, 100)
        rows = (areaComprimentoM / tamanhoCelulaM).toInt().coerceIn(1, 100)
        gradeAlturas = FloatArray(cols * rows) { 0f }
        azimutesVisitados.clear()
        centroMesa = poseCentro
    }

    /** Legado (v2): base 30x30cm centrada no toque. Mantido para compatibilidade. */
    fun definirBaseDaMesa(poseToque: Pose) {
        definirBanca(poseToque, 0.30f, 0.30f)
    }

    fun resetar() {
        centroMesa = null
        gradeAlturas.fill(0f)
        azimutesVisitados.clear()
    }

    fun estaAtivo(): Boolean = centroMesa != null

    fun obterCentro(): Pose? = centroMesa

    /** Percentual da volta de 360 graus ao redor da banca já coberta (0 a 100). */
    fun voltaPercentual(): Int = (azimutesVisitados.size * 100) / 36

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
            // Azimute da câmera ao redor do centro da banca (qualquer ponto de vista).
            val azimuteGraus = Math.toDegrees(
                atan2(
                    (cameraPose.tx() - base.tx()).toDouble(),
                    (cameraPose.tz() - base.tz()).toDouble()
                )
            ).toFloat()
            val balde = ((azimuteGraus + 360f) % 360f / 10f).toInt().coerceIn(0, 35)
            azimutesVisitados.add(balde)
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
                    // Ponto em coordenadas do mundo: funciona de cima e de lado.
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
            if (h > 0.01f) {
                volumeM3 += h * areaCelulaM2
                if (h > alturaMaxM) alturaMaxM = h
                celulasPreenchidas++
            }
        }
        val cobertura = if (gradeAlturas.isEmpty()) 0 else (celulasPreenchidas * 100) / gradeAlturas.size
        return ResultadoMedicao(
            volumeLitros = volumeM3 * 1000f,
            alturaMaxCm = alturaMaxM * 100f,
            coberturaPercentual = cobertura,
            celulasPreenchidas = celulasPreenchidas,
            totalCelulas = gradeAlturas.size
        )
    }
}

data class ResultadoMedicao(
    val volumeLitros: Float,
    val alturaMaxCm: Float,
    val coberturaPercentual: Int,
    val celulasPreenchidas: Int,
    val totalCelulas: Int
)
