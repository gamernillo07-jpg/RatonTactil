package com.example.ratontactil

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(MouseTouchService.PREFS, MODE_PRIVATE)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        root.addView(TextView(this).apply {
            text = "Ratón a Toque"
            textSize = 24f
        })

        status = TextView(this).apply { setPadding(0, pad, 0, pad) }
        root.addView(status)

        root.addView(Switch(this).apply {
            text = "Activar conversión ratón → toque"
            isChecked = prefs.getBoolean(MouseTouchService.KEY_ENABLED, true)
            setOnCheckedChangeListener { _, c ->
                prefs.edit().putBoolean(MouseTouchService.KEY_ENABLED, c).apply()
                MouseTouchService.instance?.refresh()
            }
        })

        root.addView(Switch(this).apply {
            text = "Usar en todas las apps (si no, solo en Hearthstone)"
            isChecked = prefs.getBoolean(MouseTouchService.KEY_ALWAYS, false)
            setPadding(0, pad, 0, pad)
            setOnCheckedChangeListener { _, c ->
                prefs.edit().putBoolean(MouseTouchService.KEY_ALWAYS, c).apply()
                MouseTouchService.instance?.refresh()
            }
        })

        root.addView(Button(this).apply {
            text = "1. Abrir ajustes de accesibilidad"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })

        root.addView(Button(this).apply {
            text = "Info de la app (permitir ajustes restringidos)"
            setOnClickListener {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$packageName"))
                )
            }
        })

        root.addView(TextView(this).apply {
            setPadding(0, pad, 0, 0)
            text = "Pasos:\n" +
                "1. Si el servicio sale en gris: Info de la app > ⋮ (arriba a la derecha) > Permitir ajustes restringidos.\n" +
                "2. Ajustes de accesibilidad > Apps instaladas > Ratón a Toque > Activar.\n" +
                "3. Abre Hearthstone. Clic izquierdo = toque (mantén y arrastra para mover cartas). " +
                "Clic derecho = Atrás.\n\n" +
                "Si se queda sin responder, desactiva el servicio en accesibilidad."
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        status.text = if (MouseTouchService.instance != null)
            "Servicio: ACTIVO ✔" else "Servicio: desactivado ✘"
    }
}
