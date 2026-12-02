package com.amar.snapmapper

import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private val dp get() = resources.displayMetrics.density

    private fun color(id: Int) = getColor(id)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), 0, px(16), px(24))
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(0, bars.top, 0, bars.bottom)
                insets
            }
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun changed() {
        render()
    }

    // ---- Pantalla principal ----

    private fun render() {
        val y = scroll.scrollY
        content.removeAllViews()

        content.addView(text("SnapMapper", 30f, color(R.color.text), medium = true).apply {
            setPadding(px(8), px(28), px(8), px(2))
        })
        content.addView(text("Personaliza tu botón Snap Key", 14f, color(R.color.text_secondary)).apply {
            setPadding(px(8), 0, px(8), px(20))
        })

        content.addView(statusCard())

        permissionsCard()?.let {
            section("Permisos pendientes")
            content.addView(it)
        }

        // Acciones normales
        section("Snap Key")
        content.addView(card(Gesture.entries.map { gestureRow(it, Scope.NORMAL) }))

        // Pantalla bloqueada
        section("Con pantalla bloqueada")
        val lockedRows = mutableListOf<View>(
            switchRow(
                "Acciones distintas al estar bloqueado",
                "Se usa cuando la pantalla está apagada o bloqueada",
                prefs.lockedActionsEnabled,
            ) { prefs.lockedActionsEnabled = it; changed() }
        )
        if (prefs.lockedActionsEnabled) lockedRows += Gesture.entries.map { gestureRow(it, Scope.LOCKED) }
        content.addView(card(lockedRows))

        // Por aplicación
        section("En aplicaciones específicas")
        val appRows = prefs.appRules.map { appRuleRow(it) } + row(
            "Añadir aplicación",
            "Cambia la acción de 1 toque mientras esa app esté abierta",
            plus = true
        ) {
            addAppRule()
        }
        content.addView(card(appRows))

        // Comportamiento
        section("Comportamiento")
        content.addView(
            card(
                listOf(
                    switchRow("Vibrar al pulsar", "Una vibración suave al ejecutar una acción", prefs.vibrate) {
                        prefs.vibrate = it
                    },
                    switchRow("Confirmación en pantalla", "Una pequeña píldora junto a la cámara muestra qué se ejecutó", prefs.showPopup) {
                        prefs.showPopup = it; changed()
                    },
                    switchRow("Pausar en llamadas", "Ignora el Snap Key mientras estás en una llamada", prefs.pauseInCalls) {
                        prefs.pauseInCalls = it
                    },
                    row("Velocidad de toques múltiples", speedLabel(prefs.doublePressMs)) { pickSpeed() },
                )
            )
        )

        // Avanzado
        section("Avanzado")
        val adv = mutableListOf<View>(
            switchRow("Ajustes avanzados", "Tiempos exactos e historial de pulsaciones", prefs.advanced) {
                prefs.advanced = it; render()
            }
        )
        if (prefs.advanced) {
            adv += row("Ventana entre toques", "${prefs.doublePressMs} ms · espera para detectar 2 o 3 toques") {
                askDoubleMs()
            }
            if (prefs.showPopup) {
                val off = prefs.islandOffsetDp
                adv += row("Posición de la píldora", "Alinea la píldora con la cámara · ${if (off > 0) "+" else ""}$off dp") {
                    adjustIsland()
                }
            }
            val last = prefs.history.firstOrNull()
            adv += row("Historial de pulsaciones", last ?: "Sin pulsaciones aún") { showHistory() }
        }
        content.addView(card(adv))

        content.addView(
            text(
                "Sin consumo de batería en segundo plano. SnapMapper solo se despierta cuando pulsas el Snap Key.",
                12f, color(R.color.text_secondary)
            ).apply {
                gravity = Gravity.CENTER
                setPadding(px(24), px(20), px(24), px(8))
            }
        )
        scroll.post { scroll.scrollTo(0, y) }
    }

    // ---- Estado / configuración ----

    private fun snapKeyOnTranslate(): Boolean = try {
        Settings.System.getString(contentResolver, "oplus_action_button_switch_state") == "translate"
    } catch (e: Exception) {
        false
    }

    private fun statusCard(): View {
        val translate = snapKeyOnTranslate()
        val rows = mutableListOf<View>()
        val last = PressEngine.lastPressAt
        rows += heroRow(
            ready = translate,
            title = if (translate) "Snap Key listo" else "Falta un paso",
            summary = when {
                !translate -> "Pon el Snap Key en \"Traducir\" para que llegue a SnapMapper."
                last == 0L -> "Pulsa el botón Snap Key para probarlo."
                else -> "Última pulsación: ${DateUtils.getRelativeTimeSpanString(last)}"
            },
        )
        if (!translate) {
            rows += stepRow(
                "1", "Configura el Snap Key en \"Traducir\"",
                "Ajustes → Snap Key → Traducir (o Ajustes adicionales → Snap Key)",
                onClick = null,
            )
        }
        return card(rows)
    }

    // ---- Permisos según las acciones elegidas ----

    private fun allActions(): Set<KeyAction> = buildSet {
        for (g in Gesture.entries) {
            add(prefs.action(g))
            if (prefs.lockedActionsEnabled) add(prefs.action(g, Scope.LOCKED))
        }
        prefs.appRules.forEach { add(prefs.action(Gesture.SINGLE, Scope.app(it))) }
    }

    private fun lockAdmin() = ComponentName(this, LockAdminReceiver::class.java)
    private fun isLockAdmin() = getSystemService(DevicePolicyManager::class.java).isAdminActive(lockAdmin())
    private fun hasDndAccess() = getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
    private fun hasUsageAccess(): Boolean {
        val ops = getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun permissionsCard(): View? {
        val actions = allActions()
        val rows = mutableListOf<View>()

        if (KeyAction.SCREENSHOT in actions && !CaptureService.armed) {
            rows += stepRow("!", "Configurar captura de pantalla", "Permiso único para capturas. Sin usar Accesibilidad.") {
                ProjectionActivity.request(this, capture = false)
            }
        }
        if (CaptureService.armed) {
            rows += row("Captura de pantalla lista", "Toca para desactivar y quitar la notificación") {
                CaptureService.stop(this); render()
            }
        }
        if ((KeyAction.DND in actions || KeyAction.RING_MODE in actions) && !hasDndAccess()) {
            rows += stepRow("!", "Permitir \"No molestar\"", "Necesario para activar No molestar o modo Silencio") {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        }
        if (KeyAction.LOCK_SCREEN in actions && !isLockAdmin()) {
            rows += stepRow("!", "Permitir \"Bloquear pantalla\"", "Otorga permiso de administrador solo para bloquear el teléfono") {
                val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, lockAdmin())
                    .putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "SnapMapper usa este permiso únicamente para bloquear la pantalla desde el Snap Key."
                    )
                startActivity(i)
            }
        }
        if (!Settings.canDrawOverlays(this)) {
            rows += stepRow(
                "!", "Permitir abrir desde cualquier pantalla",
                "\"Mostrar sobre otras aplicaciones\": permite abrir apps, Gemini y Circle to Search con 1, 2 o 3 toques y mostrar la píldora"
            ) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }
        if (prefs.appRules.isNotEmpty() && !hasUsageAccess()) {
            rows += stepRow("!", "Permitir acciones por aplicación", "\"Acceso de uso\": permite saber qué aplicación tienes abierta") {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        }
        return if (rows.isEmpty()) null else card(rows)
    }

    private fun heroRow(ready: Boolean, title: String, summary: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(20), px(18), px(20), px(18))
        }
        val badgeColor = color(if (ready) R.color.ok else R.color.warn)
        row.addView(TextView(this).apply {
            text = if (ready) "✓" else "!"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(badgeColor)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor((badgeColor and 0x00FFFFFF) or 0x26000000)
            }
        }, LinearLayout.LayoutParams(px(44), px(44)))
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), 0, 0, 0)
        }
        col.addView(text(title, 18f, color(R.color.text), medium = true))
        col.addView(text(summary, 13f, color(R.color.text_secondary)).apply { setPadding(0, px(2), 0, 0) })
        row.addView(col, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        return row
    }

    private fun stepRow(number: String, title: String, summary: String, onClick: (() -> Unit)?): View {
        val row = baseRow(onClick)
        row.addView(TextView(this).apply {
            text = number
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(color(R.color.accent))
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color(R.color.accent_soft))
            }
        }, LinearLayout.LayoutParams(px(26), px(26)).apply { marginEnd = px(14) })
        row.addView(titleSummary(title, summary), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (onClick != null) row.addView(chevron())
        return row
    }

    // ---- Filas de acciones y selectores ----

    private fun actionSummary(g: Gesture, scope: Scope): String {
        val a = prefs.action(g, scope)
        return when (a) {
            KeyAction.LAUNCH_APP -> "Abrir ${ActionRunner.ctxLabel(this, prefs.appPackage(g, scope)) ?: "una aplicación"}"
            KeyAction.OPEN_URL -> prefs.url(g, scope)?.let { "Abrir $it" } ?: a.label
            else -> a.label
        }
    }

    private fun gestureRow(g: Gesture, scope: Scope): View {
        val a = prefs.action(g, scope)
        return row(g.label, actionSummary(g, scope), highlight = a != KeyAction.NONE) {
            pickAction(g, scope, g.label)
        }
    }

    private fun pickAction(g: Gesture, scope: Scope, title: String, onDone: () -> Unit = { changed() }) {
        val actions = KeyAction.entries
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(actions.map { it.label }.toTypedArray(), actions.indexOf(prefs.action(g, scope))) { d, i ->
                d.dismiss()
                when (val a = actions[i]) {
                    KeyAction.LAUNCH_APP -> pickApp("¿Qué aplicación abrir?") { pkg ->
                        prefs.setAppPackage(g, pkg, scope)
                        prefs.setAction(g, KeyAction.LAUNCH_APP, scope)
                        onDone()
                    }
                    KeyAction.OPEN_URL -> askUrl(g, scope, onDone)
                    KeyAction.ASSISTANT -> {
                        prefs.setAction(g, a, scope)
                        Toast.makeText(
                            this,
                            "Tip: pon Gemini como app de asistencia predeterminada en Ajustes de Android",
                            Toast.LENGTH_LONG
                        ).show()
                        onDone()
                    }
                    else -> { prefs.setAction(g, a, scope); onDone() }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun pickApp(title: String, exclude: Collection<String> = emptyList(), onPicked: (String) -> Unit) {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName && it.first !in exclude }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(apps.map { it.second }.toTypedArray()) { _, i -> onPicked(apps[i].first) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun askUrl(g: Gesture, scope: Scope, onDone: () -> Unit) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            hint = "https://…"
            setText(prefs.url(g, scope) ?: "")
        }
        AlertDialog.Builder(this)
            .setTitle("¿Qué enlace abrir?")
            .setView(padded(input))
            .setPositiveButton("Guardar") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isNotEmpty()) {
                    prefs.setUrl(g, url, scope)
                    prefs.setAction(g, KeyAction.OPEN_URL, scope)
                }
                onDone()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---- Reglas por aplicación ----

    private fun appRuleRow(pkg: String): View {
        val label = ActionRunner.ctxLabel(this, pkg) ?: pkg
        val scope = Scope.app(pkg)
        return row(label, "1 toque: ${actionSummary(Gesture.SINGLE, scope)}", highlight = true) {
            AlertDialog.Builder(this)
                .setTitle(label)
                .setItems(arrayOf("Cambiar acción", "Eliminar")) { _, i ->
                    if (i == 0) pickAction(Gesture.SINGLE, scope, "1 toque en $label")
                    else { prefs.appRules = prefs.appRules - pkg; changed() }
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }
    }

    private fun addAppRule() {
        pickApp("Elige una aplicación", exclude = prefs.appRules) { pkg ->
            val label = ActionRunner.ctxLabel(this, pkg) ?: pkg
            pickAction(Gesture.SINGLE, Scope.app(pkg), "1 toque en $label") {
                prefs.appRules = prefs.appRules + pkg
                changed()
            }
        }
    }

    // ---- Tiempos ----

    private val speeds = listOf(250 to "Rápida", 350 to "Normal", 500 to "Relajada")

    private fun speedLabel(ms: Int): String =
        speeds.firstOrNull { it.first == ms }?.second ?: "Personalizada ($ms ms)"

    private fun pickSpeed() {
        val current = speeds.indexOfFirst { it.first == prefs.doublePressMs }
        AlertDialog.Builder(this)
            .setTitle("Velocidad de toques múltiples")
            .setSingleChoiceItems(speeds.map { "${it.second} · ${it.first} ms" }.toTypedArray(), current) { d, i ->
                prefs.doublePressMs = speeds[i].first
                d.dismiss()
                changed()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun askDoubleMs() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(prefs.doublePressMs.toString())
            setSelectAllOnFocus(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Ventana entre toques")
            .setMessage(
                "Cuánto tiempo espera SnapMapper por otro toque, en milisegundos (100–1000). " +
                    "Menor tiempo hace más rápido el toque único; mayor tiempo facilita 2 y 3 toques."
            )
            .setView(padded(input))
            .setPositiveButton("Guardar") { _, _ ->
                input.text.toString().toIntOrNull()?.let { prefs.doublePressMs = it.coerceIn(100, 1000) }
                changed()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun adjustIsland() {
        val canShow = Settings.canDrawOverlays(this)
        val value = text("", 16f, color(R.color.text)).apply { gravity = Gravity.CENTER }
        fun show() {
            val off = prefs.islandOffsetDp
            value.text = "${if (off > 0) "+" else ""}$off dp"
            if (canShow) PressEngine.previewIsland(this)
        }
        fun stepButton(label: String, delta: Int) = TextView(this).apply {
            text = label
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(color(R.color.accent))
            background = GradientDrawable().apply {
                cornerRadius = px(20).toFloat()
                setColor(color(R.color.accent_soft))
            }
            setOnClickListener {
                prefs.islandOffsetDp = (prefs.islandOffsetDp + delta).coerceIn(-30, 30)
                show()
            }
        }
        val rowView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(24), px(16), px(24), px(8))
            addView(stepButton("Subir", -1), LinearLayout.LayoutParams(0, px(44), 1f))
            addView(value, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(stepButton("Bajar", +1), LinearLayout.LayoutParams(0, px(44), 1f))
        }
        AlertDialog.Builder(this)
            .setTitle("Posición de la píldora")
            .setMessage(
                if (!canShow) "Activa primero \"Mostrar sobre otras aplicaciones\" para ver la píldora."
                else "Toca Subir o Bajar hasta que la píldora quede centrada con la cámara."
            )
            .setView(rowView)
            .setPositiveButton("Listo") { _, _ -> render() }
            .setNeutralButton("Restablecer") { _, _ ->
                prefs.islandOffsetDp = 0
                if (canShow) PressEngine.previewIsland(this)
                render()
            }
            .show()
        show()
    }

    private fun showHistory() {
        val items = prefs.history
        AlertDialog.Builder(this)
            .setTitle("Historial de pulsaciones")
            .setItems(if (items.isEmpty()) arrayOf("Sin pulsaciones aún") else items.toTypedArray(), null)
            .setPositiveButton("Cerrar", null)
            .setNeutralButton("Limpiar") { _, _ -> prefs.clearHistory(); render() }
            .show()
    }

    // ---- Componentes visuales estilo ColorOS ----

    private fun section(title: String) {
        content.addView(text(title, 13f, color(R.color.section)).apply {
            setPadding(px(12), px(24), px(12), px(8))
        })
    }

    private fun card(rows: List<View>): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = px(22).toFloat()
                setColor(color(R.color.card))
            }
            clipToOutline = true
        }
        rows.forEachIndexed { i, r ->
            if (i > 0) card.addView(View(this).apply {
                setBackgroundColor(color(R.color.divider))
            }, LinearLayout.LayoutParams(MATCH_PARENT, maxOf(1, (0.5f * dp).toInt())).apply {
                marginStart = px(20); marginEnd = px(20)
            })
            card.addView(r)
        }
        return card
    }

    private fun baseRow(onClick: (() -> Unit)?): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = px(64)
        setPadding(px(20), px(14), px(16), px(14))
        if (onClick != null) {
            background = RippleDrawable(
                ColorStateList.valueOf(color(R.color.divider)), null, ColorDrawable(0xFFFFFFFF.toInt())
            )
            setOnClickListener { onClick() }
        }
    }

    private fun row(
        title: String,
        summary: String,
        highlight: Boolean = false,
        plus: Boolean = false,
        onClick: () -> Unit,
    ): View {
        val row = baseRow(onClick)
        if (plus) {
            row.addView(TextView(this).apply {
                text = "+"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(color(R.color.accent))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color(R.color.accent_soft))
                }
            }, LinearLayout.LayoutParams(px(30), px(30)).apply { marginEnd = px(14) })
        }
        row.addView(titleSummary(title, summary, highlight), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (!plus) row.addView(chevron())
        return row
    }

    private fun switchRow(title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val sw = Switch(this).apply {
            isChecked = checked
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()))
            trackTintList = ColorStateList(states, intArrayOf(color(R.color.accent), color(R.color.track_off)))
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }
        val row = baseRow { sw.toggle() }
        row.addView(titleSummary(title, summary), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(sw)
        return row
    }

    private fun titleSummary(title: String, summary: String, highlight: Boolean = false): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(title, 16f, color(R.color.text)))
            addView(text(summary, 13f, color(if (highlight) R.color.accent else R.color.text_secondary)).apply {
                setPadding(0, px(3), 0, 0)
            })
        }

    private fun chevron() = text("›", 22f, color(R.color.text_secondary)).apply {
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        setPadding(px(12), 0, 0, px(2))
    }

    private fun padded(v: View) = LinearLayout(this).apply {
        setPadding(px(24), px(8), px(24), 0)
        addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun text(s: String, size: Float, c: Int, medium: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(c)
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }

    private fun px(v: Int) = (v * dp).toInt()
}
