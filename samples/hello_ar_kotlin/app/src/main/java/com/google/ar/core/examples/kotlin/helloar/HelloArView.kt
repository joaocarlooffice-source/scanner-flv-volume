package com.google.ar.core.examples.kotlin.helloar

import android.content.res.Resources
import android.graphics.Color
import android.opengl.GLSurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.ar.core.Config
import com.google.ar.core.examples.java.common.helpers.SnackbarHelper
import com.google.ar.core.examples.java.common.helpers.TapHelper

/** Contains UI elements for Hello AR. */
class HelloArView(val activity: HelloArActivity) : DefaultLifecycleObserver {
  val root: View = View.inflate(activity, R.layout.activity_main, null)
  val surfaceView = root.findViewById<GLSurfaceView>(R.id.surfaceview)
  val settingsButton =
    root.findViewById<ImageButton>(R.id.settings_button).apply {
      setOnClickListener { v ->
        PopupMenu(activity, v).apply {
          setOnMenuItemClickListener { item ->
            when (item.itemId) {
              R.id.depth_settings -> {
                launchDepthSettingsMenuDialog()
                true
              }
              R.id.instant_placement_settings -> {
                launchInstantPlacementSettingsMenuDialog()
                true
              }
              else -> false
            }
          }
          inflate(R.menu.settings_menu)
          show()
        }
      }
    }

  // V3: medidas da banca (cm) digitadas no HUD. Defaults 120 x 80.
  val etComprimento = root.findViewById<EditText>(R.id.etComprimento)
  val etLargura = root.findViewById<EditText>(R.id.etLargura)

  val btnIniciarCaptura =
    root.findViewById<Button>(R.id.btnIniciarCaptura).apply {
      setOnClickListener {
        val dimensoes = lerDimensoesBancaCm()
        activity.renderer.comprimentoBancaCm = dimensoes.first
        activity.renderer.larguraBancaCm = dimensoes.second
        if (activity.renderer.volumeCalculator.estaAtivo()) {
          activity.renderer.iniciarCaptura()
        } else {
          // Banca ainda sem centro: o proximo toque na superficie define a base
          // e a captura comeca automaticamente.
          activity.renderer.aguardarInicioAposToque = true
          root.findViewById<TextView>(R.id.tvVolume)?.text =
            "Toque no centro da banca para definir a base"
        }
      }
    }

  val btnFinalizar =
    root.findViewById<Button>(R.id.btnFinalizar).apply {
      setOnClickListener {
        activity.renderer.finalizarCaptura()
        isEnabled = false
        btnIniciarCaptura.isEnabled = true
      }
    }

  val btnZerar =
    root.findViewById<Button>(R.id.btnZerar).apply {
      setOnClickListener {
        activity.renderer.resetarMedicao()
        root.findViewById<TextView>(R.id.tvVolume)?.text =
          "Toque no centro da banca para definir a base"
        btnIniciarCaptura.isEnabled = true
        btnFinalizar.isEnabled = false
      }
    }

  val session
    get() = activity.arCoreSessionHelper.session
  val snackbarHelper = SnackbarHelper()
  val tapHelper = TapHelper(activity).also { surfaceView.setOnTouchListener(it) }

  init {
    aplicarFormatoCamera3por4()
  }

  /** Le as medidas da banca digitadas no HUD (cm), com defaults 120 x 80. */
  fun lerDimensoesBancaCm(): Pair<Float, Float> {
    val comprimento =
      etComprimento.text.toString().toFloatOrNull()?.coerceIn(20f, 300f) ?: 120f
    val largura = etLargura.text.toString().toFloatOrNull()?.coerceIn(20f, 300f) ?: 80f
    return Pair(comprimento, largura)
  }

  // Camera 3:4 retrato (letterbox): a pre-visualizacao ocupa toda a largura da
  // tela e tem altura = largura * 4 / 3, centralizada verticalmente sobre o
  // fundo preto do layout. Assim a banca cabe na tela sem afastar o celular.
  // O ARCore continua renderizando no tamanho da superficie (sem viewport 9:16
  // fixo): ao mudar o tamanho do GLSurfaceView o renderer recebe onSurfaceChanged.
  private fun aplicarFormatoCamera3por4() {
    root.setBackgroundColor(Color.BLACK)
    surfaceView.viewTreeObserver.addOnGlobalLayoutListener(
      object : ViewTreeObserver.OnGlobalLayoutListener {
        override fun onGlobalLayout() {
          val largura = surfaceView.width
          if (largura <= 0) return
          var altura = largura * 4 / 3
          val alturaRaiz = root.height
          if (alturaRaiz > 0 && altura > alturaRaiz) altura = alturaRaiz
          val params = surfaceView.layoutParams
          if (params.height != altura) {
            params.width = ViewGroup.LayoutParams.MATCH_PARENT
            params.height = altura
            if (params is RelativeLayout.LayoutParams) {
              params.addRule(RelativeLayout.CENTER_IN_PARENT)
            }
            surfaceView.layoutParams = params
          }
        }
      }
    )
  }

  override fun onResume(owner: LifecycleOwner) {
    surfaceView.onResume()
  }

  override fun onPause(owner: LifecycleOwner) {
    surfaceView.onPause()
  }

  /**
   * Shows a pop-up dialog on the first tap in HelloARRenderer, determining whether the user wants
   * to enable depth-based occlusion. The result of this dialog can be retrieved with
   * DepthSettings.useDepthForOcclusion().
   */
  fun showOcclusionDialogIfNeeded() {
    val session = session ?: return
    val isDepthSupported = session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
    if (!activity.depthSettings.shouldShowDepthEnableDialog() || !isDepthSupported) {
      return // Don't need to show dialog.
    }
    // Asks the user whether they want to use depth-based occlusion.
    AlertDialog.Builder(activity)
      .setTitle(R.string.options_title_with_depth)
      .setMessage(R.string.depth_use_explanation)
      .setPositiveButton(R.string.button_text_enable_depth) { _, _ ->
        activity.depthSettings.setUseDepthForOcclusion(true)
      }
      .setNegativeButton(R.string.button_text_disable_depth) { _, _ ->
        activity.depthSettings.setUseDepthForOcclusion(false)
      }
      .show()
  }

  private fun launchInstantPlacementSettingsMenuDialog() {
    val resources = activity.resources
    val strings = resources.getStringArray(R.array.instant_placement_options_array)
    val checked = booleanArrayOf(activity.instantPlacementSettings.isInstantPlacementEnabled)
    AlertDialog.Builder(activity)
      .setTitle(R.string.options_title_instant_placement)
      .setMultiChoiceItems(strings, checked) { _, which, isChecked -> checked[which] = isChecked }
      .setPositiveButton(R.string.done) { _, _ ->
        val session = session ?: return@setPositiveButton
        activity.instantPlacementSettings.isInstantPlacementEnabled = checked[0]
        activity.configureSession(session)
      }
      .show()
  }

  /** Shows checkboxes to the user to facilitate toggling of depth-based effects. */
  private fun launchDepthSettingsMenuDialog() {
    val session = session ?: return
    // Shows the dialog to the user.
    val resources: Resources = activity.resources
    val checkboxes =
      booleanArrayOf(
        activity.depthSettings.useDepthForOcclusion(),
        activity.depthSettings.depthColorVisualizationEnabled()
      )
    if (session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
      // With depth support, the user can select visualization options.
      val stringArray = resources.getStringArray(R.array.depth_options_array)
      AlertDialog.Builder(activity)
        .setTitle(R.string.options_title_with_depth)
        .setMultiChoiceItems(stringArray, checkboxes) { _, which, isChecked ->
          checkboxes[which] = isChecked
        }
        .setPositiveButton(R.string.done) { _, _ ->
          activity.depthSettings.setUseDepthForOcclusion(checkboxes[0])
          activity.depthSettings.setDepthColorVisualizationEnabled(checkboxes[1])
        }
        .show()
    } else {
      // Without depth support, no settings are available.
      AlertDialog.Builder(activity)
        .setTitle(R.string.options_title_without_depth)
        .setPositiveButton(R.string.done) { _, _ -> /* No settings to apply. */ }
        .show()
    }
  }
}
