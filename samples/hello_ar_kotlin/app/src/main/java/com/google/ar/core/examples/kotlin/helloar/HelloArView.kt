/*
 * Copyright 2021 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.google.ar.core.examples.kotlin.helloar

import android.content.res.Resources
import android.graphics.Color
import android.opengl.GLSurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.RelativeLayout
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.ar.core.Config
import com.google.ar.core.examples.java.common.helpers.SnackbarHelper
import com.google.ar.core.examples.java.common.helpers.TapHelper

/** Contains UI elements for Hello AR. */
class HelloArView(val activity: HelloArActivity) : DefaultLifecycleObserver {
  val root = View.inflate(activity, R.layout.activity_main, null)
  val surfaceView = root.findViewById<GLSurfaceView>(R.id.surfaceview)
  val settingsButton =
    root.findViewById<ImageButton>(R.id.settings_button).apply {
      setOnClickListener { v ->
        PopupMenu(activity, v).apply {
          setOnMenuItemClickListener { item ->
            when (item.itemId) {
              R.id.depth_settings -> launchDepthSettingsMenuDialog()
              R.id.instant_placement_settings -> launchInstantPlacementSettingsMenuDialog()
              else -> null
            } != null
          }
          inflate(R.menu.settings_menu)
          show()
        }
      }
    }
  val btnZerar = root.findViewById<android.widget.Button>(R.id.btnZerar).apply { setOnClickListener { activity.renderer.resetarMedicao(); root.findViewById<android.widget.TextView>(R.id.tvVolume)?.text = "Aponte para a mesa e toque para definir a base (30x30cm)" } }
  val session
    get() = activity.arCoreSessionHelper.session
  val snackbarHelper = SnackbarHelper()
  val tapHelper = TapHelper(activity).also { surfaceView.setOnTouchListener(it) }

  init {
    aplicarFormatoCamera3por4()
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

  /** Shows a pop-up dialog on the first call, if the user hasn't already acknowledged. */
  fun showOcclusionDialogIfNeeded() {
    val sharedPreferences = activity.getSharedPreferences("HelloAr", android.content.Context.MODE_PRIVATE)
    if (sharedPreferences.getBoolean("occlusion_dialog_seen", false)) {
      return
    }
    AlertDialog.Builder(activity)
      .setTitle("Occlusion")
      .setMessage("This sample uses the Depth API to occlude virtual objects behind real objects.")
      .setPositiveButton("OK") { dialog, _ -> dialog.dismiss() }
      .setOnDismissListener { sharedPreferences.edit().putBoolean("occlusion_dialog_seen", true).apply() }
      .show()
  }

  /** Shows a pop-up dialog when the settings button is tapped. */
  fun launchInstantPlacementSettingsMenuDialog() {
    val resources = activity.resources
    val strings = resources.getStringArray(R.array.instant_placement_options_array)
    val checked = booleanArrayOf(session?.isInstantPlacementEnabled == true)
    AlertDialog.Builder(activity)
      .setTitle("Instant Placement Settings")
      .setSingleChoiceItems(strings, if (checked[0]) 0 else 1) { dialog, which ->
        checked[0] = which == 0
        session?.let { it.isInstantPlacementEnabled = checked[0] }
        dialog.dismiss()
      }
      .show()
  }

  /** Shows a pop-up dialog when the settings button is tapped. */
  fun launchDepthSettingsMenuDialog() {
    val resources = activity.resources
    val strings = resources.getStringArray(R.array.depth_options_array)
    val checked = booleanArrayOf(session?.isDepthModeSupported(Config.DepthMode.AUTOMATIC) == true)
    AlertDialog.Builder(activity)
      .setTitle("Depth Settings")
      .setSingleChoiceItems(strings, if (checked[0]) 0 else 1) { dialog, which ->
        checked[0] = which == 0
        session?.let {
          it.config = it.config.apply { depthMode = if (checked[0]) Config.DepthMode.AUTOMATIC else Config.DepthMode.DISABLED }
        }
        dialog.dismiss()
      }
      .show()
  }
}
