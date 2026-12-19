
package com.lilishop.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private val prefs by lazy {
        getSharedPreferences("lili_shop_local", MODE_PRIVATE)
    }

    private lateinit var content: LinearLayout
    private var currentUser: JSONObject? = null

    private val handler = Handler(Looper.getMainLooper())
    private val idleTimeout = Runnable {
        val user = currentUser
        if (user != null) {
            logEvent(user.optString("username"), "Cierre automático por inactividad")
            currentUser = null
            showLogin()
            toast("Sesión cerrada por inactividad.")
        }
    }

    private val categories = listOf(
        "Hombre", "Mujer", "Niños", "Ropa nueva",
        "Segunda mano", "Belleza", "Accesorios",
        "Perfumería", "Zapatos", "Regalos",
        "Hogar", "Otros"
    )

    companion object {
        private const val USERS_KEY = "users_v2"
        private const val PRODUCTS_KEY = "products"
        private const val LOG_KEY = "access_log"

        private const val ADMIN = "ADMIN"
        private const val WORKER = "WORKER"

        private const val INVENTORY = "INVENTORY_VIEW"
        private const val PRICE = "PRICE_VIEW"

        private const val ITERATIONS = 120_000
        private const val MAX_ATTEMPTS = 5
        private const val LOCK_TIME = 5 * 60 * 1000L
        private const val IDLE_TIME = 10 * 60 * 1000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (readUsers().length() == 0) {
            showFirstAdminSetup()
        } else {
            showLogin()
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (currentUser != null) {
            scheduleIdleTimeout()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(idleTimeout)
        super.onDestroy()
    }

    private fun scheduleIdleTimeout() {
        handler.removeCallbacks(idleTimeout)
        handler.postDelayed(idleTimeout, IDLE_TIME)
    }

    // --------------------------------------------------
    // PANTALLAS GENERALES
    // --------------------------------------------------

    private fun baseScreen(title: String, subtitle: String = "") {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 18, 22, 22)
            setBackgroundColor(0xFFFFF8FB.toInt())
        }

        val scroll = ScrollView(this)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        content.addView(TextView(this).apply {
            text = title
            textSize = 29f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF9C174F.toInt())
            setPadding(0, 4, 0, 6)
        })

        if (subtitle.isNotBlank()) {
            content.addView(TextView(this).apply {
                text = subtitle
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(0xFF705B65.toInt())
                setPadding(0, 0, 0, 18)
            })
        }

        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)
    }

    private fun field(
        hintText: String,
        password: Boolean = false,
        decimal: Boolean = false
    ) = EditText(this).apply {
        hint = hintText
        textSize = 16f
        setSingleLine(true)

        inputType = when {
            password -> InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_PASSWORD
            decimal -> InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL
            else -> InputType.TYPE_CLASS_TEXT
        }

        setPadding(14, 10, 14, 10)
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
        setTextColor(0xFF59434E.toInt())
        setPadding(2, 8, 0, 2)
    }

    private fun section(value: String) = TextView(this).apply {
        text = value
        textSize = 20f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFF9C174F.toInt())
        setPadding(0, 18, 0, 8)
    }

    private fun note(value: String) = TextView(this).apply {
        text = value
        textSize = 14f
        setTextColor(0xFF33242C.toInt())
        setPadding(14, 12, 14, 12)
        setBackgroundColor(0xFFF4E5EC.toInt())
    }

    private fun button(
        value: String,
        action: () -> Unit
    ) = Button(this).apply {
        text = value
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // --------------------------------------------------
    // CONFIGURACIÓN INICIAL DE ADMINISTRADORA
    // --------------------------------------------------

    private fun showFirstAdminSetup() {
        baseScreen(
            "Lili Shop",
            "Configuración inicial · Crear cuenta administradora"
        )

        content.addView(section("Cuenta principal"))

        val username = field("Nombre de usuario")
        val password = field("Contraseña (mínimo 8 caracteres)", password = true)
        val confirm = field("Repetir contraseña", password = true)

        content.addView(label("Usuario"))
        content.addView(username)
        content.addView(label("Contraseña"))
        content.addView(password)
        content.addView(label("Confirmar contraseña"))
        content.addView(confirm)

        content.addView(button("Crear cuenta administradora") {
            val u = username.text.toString().trim()
            val p = password.text.toString()

            if (u.length < 3) {
                toast("El usuario debe tener al menos 3 caracteres.")
                return@button
            }

            if (p.length < 8) {
                toast("La contraseña debe tener al menos 8 caracteres.")
                return@button
            }

            if (p != confirm.text.toString()) {
                toast("Las contraseñas no coinciden.")
                return@button
            }

            val users = JSONArray()
            users.put(
                makeUser(
                    u,
                    "Administradora",
                    ADMIN,
                    p,
                    JSONArray()
                )
            )

            prefs.edit()
                .putString(USERS_KEY, users.toString())
                .apply()

            currentUser = users.optJSONObject(0)
            logEvent(u, "Creó la cuenta administradora")
            showHome()
        })

        content.addView(note(
            "Esta configuración se realiza una sola vez en este teléfono. " +
            "Guarda la contraseña en un lugar seguro."
        ))
    }

    // --------------------------------------------------
    // INICIO DE SESIÓN
    // --------------------------------------------------

    private fun showLogin() {
        handler.removeCallbacks(idleTimeout)
        currentUser = null

        baseScreen("Lili Shop", "Inicio de sesión")

        content.addView(section("Acceso a la aplicación"))

        val username = field("Nombre de usuario")
        val password = field("Contraseña", password = true)

        content.addView(label("Usuario"))
        content.addView(username)
        content.addView(label("Contraseña"))
        content.addView(password)

        content.addView(button("Entrar") {
            val u = username.text.toString().trim()
            val p = password.text.toString()

            if (u.isBlank() || p.isBlank()) {
                toast("Escribe tu usuario y contraseña.")
                return@button
            }

            val lockKey = lockKey(u)
            val lockUntil = prefs.getLong(lockKey + "_until", 0L)

            if (System.currentTimeMillis() < lockUntil) {
                val remaining = (
                    (lockUntil - System.currentTimeMillis()) / 60000L
                ) + 1L

                toast("Cuenta temporalmente bloqueada. Intenta en $remaining minuto(s).")
                return@button
            }

            val users = readUsers()
            var match: JSONObject? = null

            for (i in 0 until users.length()) {
                val item = users.optJSONObject(i) ?: continue

                if (
                    item.optString("username").equals(u, true) &&
                    item.optBoolean("active", true) &&
                    verifyPassword(
                        p,
                        item.optString("salt"),
                        item.optString("passwordHash")
                    )
                ) {
                    match = item
                    break
                }
            }

            if (match == null) {
                val attempts = prefs.getInt(lockKey + "_attempts", 0) + 1

                if (attempts >= MAX_ATTEMPTS) {
                    prefs.edit()
                        .putInt(lockKey + "_attempts", 0)
                        .putLong(
                            lockKey + "_until",
                            System.currentTimeMillis() + LOCK_TIME
                        )
                        .apply()

                    logEvent(u, "Bloqueo temporal por intentos fallidos")
                    toast("Demasiados intentos. Cuenta bloqueada durante 5 minutos.")
                } else {
                    prefs.edit()
                        .putInt(lockKey + "_attempts", attempts)
                        .apply()

                    logEvent(u, "Intento de acceso fallido")
                    toast("Usuario o contraseña incorrectos. Intentos: $attempts de $MAX_ATTEMPTS.")
                }

                return@button
            }

            prefs.edit()
                .remove(lockKey + "_attempts")
                .remove(lockKey + "_until")
                .apply()

            currentUser = match
            logEvent(u, "Inicio de sesión")
            showHome()
        })

        content.addView(note(
            "Cada persona debe utilizar su propia cuenta. " +
            "Si tu cuenta está bloqueada, solicita ayuda a la administradora."
        ))
    }

    // --------------------------------------------------
    // MENÚ SEGÚN EL TIPO DE CUENTA
    // --------------------------------------------------

    private fun showHome() {
        val user = currentUser ?: run {
            showLogin()
            return
        }

        val admin = user.optString("role") == ADMIN

        baseScreen(
            "Lili Shop",
            "Sesión: ${user.optString("displayName")} · " +
                if (admin) "Administradora" else "Trabajador"
        )

        content.addView(section("Menú principal"))

        if (admin) {
            content.addView(button("Gestionar trabajadores y permisos") {
                showWorkers()
            })

            content.addView(button("Registrar producto") {
                showProductForm()
            })

            content.addView(button("Ver inventario y costos") {
                showInventory()
            })

            content.addView(button("Registro de accesos") {
                showAccessLog()
            })
        } else {
            if (hasPermission(user, INVENTORY)) {
                content.addView(button("Ver inventario") {
                    showInventory()
                })
            }

            if (!hasPermission(user, INVENTORY)) {
                content.addView(note(
                    "Tu cuenta no tiene módulos habilitados. " +
                    "Solicita autorización a la administradora."
                ))
            }
        }

        content.addView(button("Cambiar mi contraseña") {
            changeOwnPassword()
        })

        content.addView(button("Cerrar sesión") {
            logEvent(user.optString("username"), "Cerró sesión")
            currentUser = null
            handler.removeCallbacks(idleTimeout)
            showLogin()
        })

        content.addView(note(
            "Los datos de esta versión permanecen en este teléfono. " +
            "La sincronización con otros dispositivos se implementará posteriormente."
        ))

        scheduleIdleTimeout()
    }

    // --------------------------------------------------
    // GESTIÓN DE TRABAJADORES
    // --------------------------------------------------

    private fun showWorkers() {
        if (!requireAdmin()) return

        baseScreen(
            "Trabajadores",
            "Administración de cuentas y permisos individuales"
        )

        content.addView(section("Crear trabajador"))

        val display = field("Nombre del trabajador")
        val username = field("Nombre de usuario")
        val password = field("Contraseña inicial (mínimo 8 caracteres)")

        val inventoryCheck = CheckBox(this).apply {
            text = "Puede ver el inventario"
            isChecked = true
        }

        val priceCheck = CheckBox(this).apply {
            text = "Puede ver precios de venta"
            isChecked = true
        }

        content.addView(label("Nombre"))
        content.addView(display)
        content.addView(label("Usuario"))
        content.addView(username)
        content.addView(label("Contraseña inicial"))
        content.addView(password)
        content.addView(inventoryCheck)
        content.addView(priceCheck)

        content.addView(button("Crear cuenta de trabajador") {
            val name = display.text.toString().trim()
            val userName = username.text.toString().trim()
            val pass = password.text.toString()

            if (name.isBlank() || userName.length < 3 || pass.length < 8) {
                toast("Revisa el nombre, el usuario y la contraseña.")
                return@button
            }

            val users = readUsers()

            for (i in 0 until users.length()) {
                if (
                    users.optJSONObject(i)?.optString("username")
                        ?.equals(userName, true) == true
                ) {
                    toast("Ese nombre de usuario ya existe.")
                    return@button
                }
            }

            val permissions = JSONArray()

            if (inventoryCheck.isChecked) permissions.put(INVENTORY)
            if (priceCheck.isChecked) permissions.put(PRICE)

            users.put(
                makeUser(
                    userName,
                    name,
                    WORKER,
                    pass,
                    permissions
                )
            )

            prefs.edit()
                .putString(USERS_KEY, users.toString())
                .apply()

            logEvent(
                currentUser?.optString("username") ?: "",
                "Creó trabajador $userName"
            )

            toast("Cuenta de trabajador creada.")
            showWorkers()
        })

        content.addView(section("Cuentas existentes"))

        val users = readUsers()
        var count = 0

        for (i in 0 until users.length()) {
            val worker = users.optJSONObject(i) ?: continue
            if (worker.optString("role") != WORKER) continue

            count++

            val active = worker.optBoolean("active", true)
            val permissions = worker.optJSONArray("permissions") ?: JSONArray()

            val summary =
                "${worker.optString("displayName")} · " +
                "@${worker.optString("username")} · " +
                if (active) "Activo" else "Desactivado"

            val permissionSummary =
                "Permisos: " +
                (if (contains(permissions, INVENTORY)) "Inventario " else "") +
                (if (contains(permissions, PRICE)) "Precios de venta" else "")

            content.addView(note("$summary\n$permissionSummary"))

            content.addView(button(
                if (active) "Desactivar cuenta" else "Activar cuenta"
            ) {
                worker.put("active", !active)
                saveUsers(users)

                logEvent(
                    currentUser?.optString("username") ?: "",
                    "${if (active) "Desactivó" else "Activó"} " +
                        worker.optString("username")
                )

                showWorkers()
            })

            content.addView(button("Editar permisos") {
                editPermissions(worker)
            })

            content.addView(button("Restablecer contraseña") {
                resetWorkerPassword(worker)
            })
        }

        if (count == 0) {
            content.addView(note("Todavía no hay trabajadores registrados."))
        }

        content.addView(button("Volver al menú") {
            showHome()
        })
    }

    private fun editPermissions(worker: JSONObject) {
        if (!requireAdmin()) return

        val choices = arrayOf(
            "Ver inventario",
            "Ver precios de venta"
        )

        val selected = booleanArrayOf(
            hasPermission(worker, INVENTORY),
            hasPermission(worker, PRICE)
        )

        AlertDialog.Builder(this)
            .setTitle("Permisos de ${worker.optString("displayName")}")
            .setMultiChoiceItems(choices, selected) {
                _, which, checked ->
                selected[which] = checked
            }
            .setPositiveButton("Guardar") { _, _ ->
                val permissions = JSONArray()

                if (selected[0]) permissions.put(INVENTORY)
                if (selected[1]) permissions.put(PRICE)

                worker.put("permissions", permissions)

                val users = readUsers()
                replaceUser(users, worker)
                saveUsers(users)

                logEvent(
                    currentUser?.optString("username") ?: "",
                    "Modificó permisos de ${worker.optString("username")}"
                )

                showWorkers()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun resetWorkerPassword(worker: JSONObject) {
        if (!requireAdmin()) return

        val newPassword = field("Nueva contraseña", password = true)
        val confirm = field("Repetir contraseña", password = true)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(newPassword)
            addView(confirm)
        }

        AlertDialog.Builder(this)
            .setTitle("Restablecer contraseña")
            .setMessage("Cuenta: ${worker.optString("username")}")
            .setView(layout)
            .setPositiveButton("Guardar") { _, _ ->
                val p = newPassword.text.toString()

                if (p.length < 8 || p != confirm.text.toString()) {
                    toast("La contraseña debe tener 8 caracteres y coincidir.")
                    return@setPositiveButton
                }

                val replacement = makeUser(
                    worker.optString("username"),
                    worker.optString("displayName"),
                    WORKER,
                    p,
                    worker.optJSONArray("permissions") ?: JSONArray()
                )

                replacement.put("active", worker.optBoolean("active", true))

                val users = readUsers()
                replaceUser(users, replacement)
                saveUsers(users)

                logEvent(
                    currentUser?.optString("username") ?: "",
                    "Restableció contraseña de ${worker.optString("username")}"
                )

                toast("Contraseña restablecida.")
                showWorkers()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // --------------------------------------------------
    // CAMBIO DE CONTRASEÑA PERSONAL
    // --------------------------------------------------

    private fun changeOwnPassword() {
        val user = currentUser ?: return

        val oldPassword = field("Contraseña actual", password = true)
        val newPassword = field("Nueva contraseña", password = true)
        val confirm = field("Repetir nueva contraseña", password = true)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(oldPassword)
            addView(newPassword)
            addView(confirm)
        }

        AlertDialog.Builder(this)
            .setTitle("Cambiar contraseña")
            .setView(layout)
            .setPositiveButton("Guardar") { _, _ ->
                if (!verifyPassword(
                    oldPassword.text.toString(),
                    user.optString("salt"),
                    user.optString("passwordHash")
                )) {
                    toast("La contraseña actual no es correcta.")
                    return@setPositiveButton
                }

                val p = newPassword.text.toString()

                if (p.length < 8 || p != confirm.text.toString()) {
                    toast("La nueva contraseña debe tener 8 caracteres y coincidir.")
                    return@setPositiveButton
                }

                val replacement = makeUser(
                    user.optString("username"),
                    user.optString("displayName"),
                    user.optString("role"),
                    p,
                    user.optJSONArray("permissions") ?: JSONArray()
                )

                replacement.put("active", user.optBoolean("active", true))

                val users = readUsers()
                replaceUser(users, replacement)
                saveUsers(users)

                currentUser = replacement

                logEvent(
                    user.optString("username"),
                    "Cambió su contraseña"
                )

                toast("Contraseña actualizada.")
                showHome()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // --------------------------------------------------
    // PRODUCTOS: SE CONSERVA LA CLAVE ORIGINAL
    // --------------------------------------------------

    private fun showProductForm() {
        if (!requireAdmin()) return

        baseScreen(
            "Registrar producto",
            "Solo la administradora puede registrar costos y recargos"
        )

        val name = field("Descripción del producto")
        val category = spinner(categories)
        val condition = spinner(listOf("Nuevo", "Segunda mano"))
        val cost = field("Costo unitario en USD", decimal = true)
        val markup = field("Recargo (%)", decimal = true).apply {
            setText("50")
        }

        val preview = TextView(this).apply {
            textSize = 17f
            setTextColor(0xFF7A1642.toInt())
        }

        content.addView(label("Descripción"))
        content.addView(name)
        content.addView(label("Categoría"))
        content.addView(category)
        content.addView(label("Estado"))
        content.addView(condition)
        content.addView(label("Costo unitario en USD"))
        content.addView(cost)
        content.addView(label("Recargo (%)"))
        content.addView(markup)
        content.addView(preview)

        content.addView(button("Calcular precio") {
            val c = numberOrNull(cost.text.toString())
            val m = numberOrNull(markup.text.toString())

            if (c == null || m == null || c < 0 || m < 0) {
                toast("Introduce un costo y recargo válidos.")
                return@button
            }

            preview.text = "Precio calculado: ${money(c * (1 + m / 100))} USD"
        })

        content.addView(button("Guardar producto") {
            val productName = name.text.toString().trim()
            val c = numberOrNull(cost.text.toString())
            val m = numberOrNull(markup.text.toString())

            if (productName.isBlank() || c == null || m == null || c < 0 || m < 0) {
                toast("Revisa el producto, el costo y el recargo.")
                return@button
            }

            val products = readProducts()

            products.put(JSONObject().apply {
                put("name", productName)
                put("category", category.selectedItem.toString())
                put("condition", condition.selectedItem.toString())
                put("cost", c)
                put("markup", m)
                put("price", c * (1 + m / 100))
                put("createdAt", System.currentTimeMillis())
            })

            prefs.edit()
                .putString(PRODUCTS_KEY, products.toString())
                .apply()

            logEvent(
                currentUser?.optString("username") ?: "",
                "Registró producto $productName"
            )

            toast("Producto guardado.")
            showInventory()
        })

        content.addView(button("Volver al menú") {
            showHome()
        })
    }

    private fun showInventory() {
        val user = currentUser ?: run {
            showLogin()
            return
        }

        val admin = user.optString("role") == ADMIN

        if (!admin && !hasPermission(user, INVENTORY)) {
            toast("No tienes permiso para ver el inventario.")
            showHome()
            return
        }

        baseScreen(
            "Inventario",
            if (admin) "Vista administrativa" else "Vista de trabajador"
        )

        val products = readProducts()

        if (products.length() == 0) {
            content.addView(note("Todavía no hay productos."))
        }

        for (i in products.length() - 1 downTo 0) {
            val p = products.optJSONObject(i) ?: continue

            val details = buildString {
                append(p.optString("name"))
                append("\n")
                append(p.optString("category"))
                append(" · ")
                append(p.optString("condition"))

                if (admin) {
                    append("\nCosto: ${money(p.optDouble("cost"))} USD")
                    append("\nRecargo: ${money(p.optDouble("markup"))}%")
                }

                if (admin || hasPermission(user, PRICE)) {
                    append("\nPrecio de venta: ${money(p.optDouble("price"))} USD")
                }
            }

            content.addView(note(details))
        }

        if (admin) {
            content.addView(button("Registrar producto") {
                showProductForm()
            })
        }

        content.addView(button("Volver al menú") {
            showHome()
        })
    }

    // --------------------------------------------------
    // REGISTRO DE ACCESOS
    // --------------------------------------------------

    private fun showAccessLog() {
        if (!requireAdmin()) return

        baseScreen(
            "Registro de accesos",
            "Actividad registrada en este teléfono"
        )

        val logs = readLogs()

        if (logs.length() == 0) {
            content.addView(note("Todavía no hay actividad registrada."))
        }

        for (i in logs.length() - 1 downTo 0) {
            val item = logs.optJSONObject(i) ?: continue

            content.addView(note(
                "${item.optString("time")}\n" +
                "${item.optString("username")} · ${item.optString("action")}"
            ))
        }

        content.addView(button("Volver al menú") {
            showHome()
        })
    }

    // --------------------------------------------------
    // SEGURIDAD Y ALMACENAMIENTO
    // --------------------------------------------------

    private fun makeUser(
        username: String,
        display: String,
        role: String,
        password: String,
        permissions: JSONArray
    ): JSONObject {
        val salt = ByteArray(16).also {
            SecureRandom().nextBytes(it)
        }

        return JSONObject().apply {
            put("username", username)
            put("displayName", display)
            put("role", role)
            put("salt", salt.joinToString("") { b -> "%02x".format(b) })
            put("passwordHash", hashPassword(password, salt))
            put("active", true)
            put("permissions", permissions)
            put("createdAt", System.currentTimeMillis())
        }
    }

    private fun hashPassword(password: String, salt: ByteArray): String {
        val spec = PBEKeySpec(
            password.toCharArray(),
            salt,
            ITERATIONS,
            256
        )

        return try {
            SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec)
                .encoded
                .joinToString("") { b -> "%02x".format(b) }
        } finally {
            spec.clearPassword()
        }
    }

    private fun verifyPassword(
        password: String,
        saltHex: String,
        expected: String
    ): Boolean = try {
        val salt = saltHex.chunked(2)
            .map { it.toInt(16).toByte() }
            .toByteArray()

        val actual = hashPassword(password, salt)

        MessageDigest.isEqual(
            actual.toByteArray(),
            expected.toByteArray()
        )
    } catch (_: Exception) {
        false
    }

    private fun readUsers(): JSONArray =
        try {
            JSONArray(prefs.getString(USERS_KEY, "[]"))
        } catch (_: Exception) {
            JSONArray()
        }

    private fun saveUsers(users: JSONArray) {
        prefs.edit()
            .putString(USERS_KEY, users.toString())
            .apply()
    }

    private fun readProducts(): JSONArray =
        try {
            JSONArray(prefs.getString(PRODUCTS_KEY, "[]"))
        } catch (_: Exception) {
            JSONArray()
        }

    private fun readLogs(): JSONArray =
        try {
            JSONArray(prefs.getString(LOG_KEY, "[]"))
        } catch (_: Exception) {
            JSONArray()
        }

    private fun replaceUser(users: JSONArray, updated: JSONObject) {
        for (i in 0 until users.length()) {
            if (
                users.optJSONObject(i)?.optString("username")
                    ?.equals(updated.optString("username"), true) == true
            ) {
                users.put(i, updated)
                return
            }
        }
    }

    private fun hasPermission(
        user: JSONObject,
        permission: String
    ): Boolean {
        if (user.optString("role") == ADMIN) return true

        return contains(
            user.optJSONArray("permissions") ?: JSONArray(),
            permission
        )
    }

    private fun contains(array: JSONArray, value: String): Boolean {
        for (i in 0 until array.length()) {
            if (array.optString(i) == value) return true
        }
        return false
    }

    private fun requireAdmin(): Boolean {
        val ok = currentUser?.optString("role") == ADMIN

        if (!ok) {
            toast("Esta función está reservada a la administradora.")
        }

        return ok
    }

    private fun lockKey(username: String): String {
        val normalized = username.lowercase(Locale.ROOT)
        return "login_lock_${normalized.hashCode()}"
    }

    private fun logEvent(username: String, action: String) {
        val logs = readLogs()

        logs.put(JSONObject().apply {
            put("username", username)
            put("action", action)
            put(
                "time",
                SimpleDateFormat(
                    "yyyy-MM-dd HH:mm:ss",
                    Locale.getDefault()
                ).format(Date())
            )
        })

        while (logs.length() > 500) {
            logs.remove(0)
        }

        prefs.edit()
            .putString(LOG_KEY, logs.toString())
            .apply()
    }

    private fun spinner(items: List<String>) = Spinner(this).apply {
        adapter = ArrayAdapter(
            this@MainActivity,
            android.R.layout.simple_spinner_dropdown_item,
            items
        )
    }

    private fun numberOrNull(value: String): Double? =
        value.trim().replace(',', '.').toDoubleOrNull()

    private fun money(value: Double): String =
        NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }.format(value)
}
