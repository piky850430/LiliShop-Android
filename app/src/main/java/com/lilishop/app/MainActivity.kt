package com.lilishop.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Typeface
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import java.net.ServerSocket
import java.net.InetSocketAddress
import java.net.InetAddress
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.Socket
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.nio.charset.StandardCharsets

class MainActivity : Activity() {

    private data class PayPeriod(val start: Long, val end: Long, val label: String)

    private val prefs by lazy {
        getSharedPreferences("lili_shop_local", MODE_PRIVATE)
    }

    private lateinit var content: LinearLayout
    private var currentUser: JSONObject? = null
    private val salesCart = linkedMapOf<String, Int>()
    private var posSearchQuery = ""
    private var selectedDiscountId = ""

    // Servidor LAN temporal: solo publica un endpoint de comprobaciÃ³n, sin datos comerciales.
    @Volatile private var lanServerRunning = false
    @Volatile private var lanServerSocket: ServerSocket? = null
    private var lanServerThread: Thread? = null
    private val lanServerPort = 8765

    private val handler = Handler(Looper.getMainLooper())
    private val idleTimeout = Runnable {
        val user = currentUser
        if (user != null) {
            if (user.optString("role") == ADMIN) stopLanServer()
            logEvent(user.optString("username"), "Cierre automÃ¡tico por inactividad")
            currentUser = null
            salesCart.clear()
            selectedDiscountId = ""
            posSearchQuery = ""
            showLogin()
            toast("SesiÃ³n cerrada por inactividad.")
        }
    }

    private val categories = listOf(
        "Hombre", "Mujer", "NiÃ±os", "Ropa nueva",
        "Segunda mano", "Belleza", "Accesorios",
        "PerfumerÃ­a", "Zapatos", "Regalos",
        "Hogar", "Otros"
    )

    companion object {
        private const val USERS_KEY = "users_v2"
        private const val PRODUCTS_KEY = "products"
        private const val BATCHES_KEY = "purchase_batches"
        private const val EXCHANGE_RATE_KEY = "exchange_rate_usd_cup_v1"
        private const val EXCHANGE_HISTORY_KEY = "exchange_rate_history_v1"
        private const val CUSTOM_CATEGORIES_KEY = "custom_product_categories"
        private const val LOG_KEY = "access_log"
        private const val SALES_KEY = "sales_records_v1"
        private const val CASH_SESSIONS_KEY = "cash_sessions_v1"
        private const val CASH_MOVEMENTS_KEY = "cash_movements_v1"
        private const val DISCOUNT_RULES_KEY = "discount_rules_v1"
        private const val FINANCE_RECORDS_KEY = "finance_records_v1"
        private const val ADMIN_COMPENSATION_HISTORY_KEY = "admin_compensation_history_v1"
        private const val PAYROLL_SETTLEMENTS_KEY = "payroll_settlements_v1"
        private const val DEVICE_ID_KEY = "device_identity_v1"
        private const val DEVICE_LABEL_KEY = "device_label_v1"
        private const val AUTHORIZED_DEVICES_KEY = "authorized_devices_v1"
        private const val INVENTORY_RESERVATIONS_KEY = "inventory_reservations_v1"
        private const val DEVICE_SOLD_QUANTITIES_KEY = "device_sold_quantities_v1"
        private const val BACKUP_CREATE_REQUEST = 7101
        private const val BACKUP_RESTORE_REQUEST = 7102
        private const val TRANSFER_EXPORT_REQUEST = 7103
        private const val TRANSFER_IMPORT_REQUEST = 7104
        private const val TRANSFER_IMPORTED_PACKAGES_KEY = "transfer_imported_packages_v1"
        private const val TRANSFER_PENDING_CASH_KEY = "transfer_pending_cash_reconciliation_v1"
        private val TRANSFER_MAGIC = "LILITR01".toByteArray(Charsets.US_ASCII)
        private val BACKUP_MAGIC = "LILIBK01".toByteArray(Charsets.US_ASCII)

        private const val ADMIN = "ADMIN"
        private const val WORKER = "WORKER"

        private const val INVENTORY = "INVENTORY_VIEW"
        private const val PRICE = "PRICE_VIEW"
        private const val PRODUCT_CREATE = "PRODUCT_CREATE"
        private const val SALES = "SALES"
        private const val CASH = "CASH"
        private const val COSTS = "COSTS"
        private const val EXPENSES = "EXPENSES"
        private const val INVESTMENTS = "INVESTMENTS"
        private const val MARGINS = "MARGINS"
        private const val PROFITS = "PROFITS"
        private const val REPORTS = "REPORTS"
        private const val EMPLOYEES = "EMPLOYEES"
        private const val DISCOUNTS = "DISCOUNTS"
        private const val PROMOTIONS = "PROMOTIONS"
        private const val BACKUPS = "BACKUPS"
        private const val ACCESS_LOG = "ACCESS_LOG"

        private val permissionModules = listOf(
            INVENTORY to "Inventario",
            PRICE to "Precios de venta",
            PRODUCT_CREATE to "Registrar y editar productos",
            SALES to "Ventas y punto de venta",
            CASH to "Caja y cierre de caja",
            COSTS to "Costos de mercancÃ­a y pacas",
            EXPENSES to "Gastos y pagos",
            INVESTMENTS to "Inversiones",
            MARGINS to "MÃ¡rgenes y recargos",
            PROFITS to "Ganancias y resultados",
            REPORTS to "Informes y estadÃ­sticas",
            EMPLOYEES to "Empleados, salarios y comisiones",
            DISCOUNTS to "Descuentos autorizados",
            PROMOTIONS to "Promociones",
            BACKUPS to "Copias de seguridad",
            ACCESS_LOG to "Registro de actividad"
        )

        // Permisos que la administradora puede asignar a trabajadores.
        // Los datos financieros sensibles y la ediciÃ³n de precios quedan reservados
        // a la administradora principal o a una delegaciÃ³n temporal vigente.
        private val workerPermissionModules = listOf(
            INVENTORY to "Consultar inventario autorizado",
            PRICE to "Consultar precios de venta",
            SALES to "Punto de venta",
            "MY_SALES" to "Mis ventas y comisiones",
            DISCOUNTS to "Aplicar descuentos autorizados"
        )

        private const val ITERATIONS = 120_000
        private const val MAX_ATTEMPTS = 5
        private const val LOCK_TIME = 5 * 60 * 1000L
        private const val IDLE_TIME = 10 * 60 * 1000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        migrateLegacyLocalDataIfNeeded()
        getOrCreateDeviceId()
        showSplashScreen()
    }

    /**
     * Migra cuentas de versiones anteriores que guardaban usuarios en
     * SharedPreferences("lili_shop_data") con contraseÃ±as en texto plano.
     * La contraseÃ±a se convierte inmediatamente a PBKDF2 con salt individual.
     */
    private fun migrateLegacyLocalDataIfNeeded() {
        try {
            val legacyPrefs = getSharedPreferences("lili_shop_data", MODE_PRIVATE)

            // Cuentas: migraciÃ³n de contraseÃ±as antiguas en texto plano a PBKDF2.
            if (!prefs.contains(USERS_KEY)) {
                val legacyJson = legacyPrefs.getString("users", null)
                if (!legacyJson.isNullOrBlank()) {
                    val legacyUsers = JSONArray(legacyJson)
                    val migratedUsers = JSONArray()
                    for (i in 0 until legacyUsers.length()) {
                        val old = legacyUsers.optJSONObject(i) ?: continue
                        val username = old.optString("username").trim()
                        val password = old.optString("password")
                        if (username.length < 3 || password.isEmpty()) continue

                        val oldRole = old.optString("role")
                        val role = if (oldRole.equals("Administradora", true) ||
                            oldRole.equals(ADMIN, true)) ADMIN else WORKER
                        val permissions = JSONArray()
                        val oldPermissions = old.optJSONArray("permissions") ?: JSONArray()
                        for (j in 0 until oldPermissions.length()) {
                            val permission = oldPermissions.optString(j)
                            if (workerPermissionModules.any { it.first == permission }) {
                                permissions.put(permission)
                            }
                        }
                        val migrated = makeUser(
                            username,
                            old.optString("displayName", old.optString("name", username)),
                            role,
                            password,
                            if (role == ADMIN) JSONArray() else permissions
                        )
                        migrated.put("active", old.optBoolean("active", true))
                        migratedUsers.put(migrated)
                    }
                    if (migratedUsers.length() > 0) {
                        saveUsers(migratedUsers)
                        logEvent("sistema", "MigrÃ³ cuentas antiguas y protegiÃ³ sus contraseÃ±as")
                    }
                }
            }

            // Productos: conserva el inventario local previo sin sobrescribir datos nuevos.
            if (!prefs.contains(PRODUCTS_KEY)) {
                val legacyProducts = legacyPrefs.getString("products", null)
                if (!legacyProducts.isNullOrBlank()) {
                    val products = JSONArray(legacyProducts)
                    for (i in 0 until products.length()) {
                        val product = products.optJSONObject(i) ?: continue
                        if (product.optString("id").isBlank()) {
                            product.put("id", "PR-MIGRADO-$i-${System.currentTimeMillis()}")
                        }
                        if (!product.has("stock")) product.put("stock", 0)
                        if (!product.has("code")) product.put("code", "")
                        if (!product.has("lot")) product.put("lot", "")
                        if (!product.has("stockMovements")) product.put("stockMovements", JSONArray())
                    }
                    prefs.edit().putString(PRODUCTS_KEY, products.toString()).apply()
                }
            }

            // CategorÃ­as personalizadas: las categorÃ­as estÃ¡ndar ya estÃ¡n en el cÃ³digo.
            if (!prefs.contains(CUSTOM_CATEGORIES_KEY)) {
                val legacyCategories = legacyPrefs.getString("categories", null)
                if (!legacyCategories.isNullOrBlank()) {
                    val oldCategories = JSONArray(legacyCategories)
                    val custom = JSONArray()
                    for (i in 0 until oldCategories.length()) {
                        val item = oldCategories.optJSONObject(i)
                        val name = item?.optString("name") ?: oldCategories.optString(i)
                        if (name.isNotBlank() && categories.none { it.equals(name, true) }) {
                            custom.put(name)
                        }
                    }
                    prefs.edit().putString(CUSTOM_CATEGORIES_KEY, custom.toString()).apply()
                }
            }
        } catch (_: Exception) {
            // La migraciÃ³n es conservadora: nunca elimina el almacenamiento anterior.
        }
    }

    private fun showSplashScreen() {
        val splash = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 32, 24, 32)
            setBackgroundColor(Color.WHITE)
        }
        val logo = ImageView(this).apply {
            run {
                val logoResourceId = context.resources.getIdentifier(
                    "lili_shop_logo", "drawable", context.packageName
                )
                if (logoResourceId != 0) setImageResource(logoResourceId)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
        }
        splash.addView(logo, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        splash.addView(TextView(this).apply {
            text = "Cargando..."
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(0xFF9C174F.toInt())
            setPadding(0, 12, 0, 8)
        })
        setContentView(splash)
        handler.postDelayed({
            if (readUsers().length() == 0) showFirstAdminSetup() else showLogin()
        }, 2000L)
    }

    private fun addBrandLogo() {
        val logo = ImageView(this).apply {
            run {
                val logoResourceId = context.resources.getIdentifier(
                    "lili_shop_logo", "drawable", context.packageName
                )
                if (logoResourceId != 0) setImageResource(logoResourceId)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            contentDescription = "Logotipo oficial de Lili Shop"
            setPadding(8, 4, 8, 10)
        }
        content.addView(logo, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(238)
        ))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun roundedBackground(
        fillColor: Int,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidth: Int = 0,
        cornerRadius: Int = 16
    ) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(fillColor)
        setCornerRadius(dp(cornerRadius).toFloat())
        if (strokeWidth > 0) setStroke(dp(strokeWidth), strokeColor)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (currentUser != null) {
            expireDelegationIfNeeded(currentUser!!)
            scheduleIdleTimeout()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(idleTimeout)
        stopLanServer()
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
            setPadding(18, 14, 18, 22)
            background = roundedBackground(0xFFFFF8FB.toInt(), cornerRadius = 0)
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
        }

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        content.addView(TextView(this).apply {
            text = title
            textSize = 29f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF9C174F.toInt())
            setPadding(0, dp(6), 0, dp(8))
        })

        content.addView(View(this).apply {
            setBackgroundColor(0xFFD8B36A.toInt())
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(2)
        ).apply {
            leftMargin = dp(48)
            rightMargin = dp(48)
            bottomMargin = dp(10)
        })

        if (subtitle.isNotBlank()) {
            content.addView(TextView(this).apply {
                text = subtitle
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(0xFF705B65.toInt())
                setPadding(0, 0, 0, dp(18))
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

        setTextColor(0xFF382832.toInt())
        setHintTextColor(0xFF9A8790.toInt())
        background = roundedBackground(
            Color.WHITE,
            0xFFE5C98F.toInt(),
            1,
            13
        )
        setPadding(dp(15), dp(13), dp(15), dp(13))
        minimumHeight = dp(50)
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
        setTextColor(0xFF59434E.toInt())
        setPadding(dp(3), dp(9), 0, dp(3))
    }

    private fun section(value: String) = TextView(this).apply {
        text = value
        textSize = 20f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFF9C174F.toInt())
        setPadding(0, dp(20), 0, dp(8))
    }

    private fun note(value: String) = TextView(this).apply {
        text = value
        textSize = 14f
        setTextColor(0xFF33242C.toInt())
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = roundedBackground(0xFFF7EAF0.toInt(), 0xFFEAD7C0.toInt(), 1, 13)
    }

    private fun button(
        value: String,
        action: () -> Unit
    ) = Button(this).apply {
        text = value
        isAllCaps = false
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        background = roundedBackground(0xFFB51F62.toInt(), 0xFFD9B56F.toInt(), 1, 15)
        minimumHeight = dp(50)
        setPadding(dp(18), dp(11), dp(18), dp(11))
        elevation = dp(2).toFloat()
        stateListAnimator = null
        setOnClickListener { action() }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // --------------------------------------------------
    // CONFIGURACIÃN INICIAL DE ADMINISTRADORA
    // --------------------------------------------------

    private fun showFirstAdminSetup() {
        baseScreen(
            "Lili Shop",
            "ConfiguraciÃ³n inicial Â· Crear cuenta administradora"
        )
        addBrandLogo()
        content.addView(section("Cuenta principal"))

        val username = field("Nombre de usuario")
        val password = field("ContraseÃ±a (mÃ­nimo 8 caracteres)", password = true)
        val confirm = field("Repetir contraseÃ±a", password = true)

        content.addView(label("Usuario"))
        content.addView(username)
        content.addView(label("ContraseÃ±a"))
        content.addView(password)
        content.addView(label("Confirmar contraseÃ±a"))
        content.addView(confirm)

        content.addView(button("Crear cuenta administradora") {
            val u = username.text.toString().trim()
            val p = password.text.toString()

            if (u.length < 3 || !u.matches(Regex("[A-Za-z0-9._-]{3,32}"))) {
                toast("El usuario debe tener entre 3 y 32 caracteres y usar solo letras, nÃºmeros, punto, guion o guion bajo.")
                return@button
            }

            if (p.length < 8) {
                toast("La contraseÃ±a debe tener al menos 8 caracteres.")
                return@button
            }

            if (p != confirm.text.toString()) {
                toast("Las contraseÃ±as no coinciden.")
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
            logEvent(u, "CreÃ³ la cuenta administradora")
            showHome()
        })

        content.addView(note(
            "Esta configuraciÃ³n se realiza una sola vez en este telÃ©fono. " +
            "Guarda la contraseÃ±a en un lugar seguro."
        ))
    }

    // --------------------------------------------------
    // INICIO DE SESIÃN
    // --------------------------------------------------

    private fun showLogin() {
        handler.removeCallbacks(idleTimeout)
        currentUser = null

        baseScreen("Lili Shop", "Inicio de sesiÃ³n")
        addBrandLogo()
        content.addView(section("Acceso a la aplicaciÃ³n"))

        val username = field("Nombre de usuario")
        val password = field("ContraseÃ±a", password = true)

        content.addView(label("Usuario"))
        content.addView(username)
        content.addView(label("ContraseÃ±a"))
        content.addView(password)

        content.addView(button("ENTRAR") {
            val u = username.text.toString().trim()
            val p = password.text.toString()

            if (u.isBlank() || p.isBlank()) {
                toast("Escribe tu usuario y contraseÃ±a.")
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
                    toast("Usuario o contraseÃ±a incorrectos. Intentos: $attempts de $MAX_ATTEMPTS.")
                }

                return@button
            }

            prefs.edit()
                .remove(lockKey + "_attempts")
                .remove(lockKey + "_until")
                .apply()

            currentUser = match
            logEvent(u, "Inicio de sesiÃ³n")
            showHome()
        })

        content.addView(note(
            "Cada persona debe utilizar su propia cuenta. " +
            "Si tu cuenta estÃ¡ bloqueada, solicita ayuda a la administradora."
        ))
    }

    // --------------------------------------------------
    // MENÃ SEGÃN EL TIPO DE CUENTA
    // --------------------------------------------------

    // Identidad local persistente del dispositivo. No depende del nombre del usuario.
    // La autorizaciÃ³n remota se implementarÃ¡ cuando exista el servidor central.
    private fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(DEVICE_ID_KEY, null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(DEVICE_ID_KEY, created).apply()
        return created
    }

    // --------------------------------------------------
    // SERVIDOR LOCAL LAN - ETAPA 9, PARTE 5
    // --------------------------------------------------

    private fun showLanServerPanel() {
        if (!requireAdmin()) return
        baseScreen("Servidor local de Lili Shop", "ConexiÃ³n inicial por Wi-Fi o punto de acceso")
        content.addView(note(
            "Este servidor solo permite comprobar que el Samsung de la administradora estÃ¡ " +
            "visible en la red local. En esta parte NO transmite inventario, usuarios, ventas, " +
            "reservas ni informaciÃ³n financiera. La sincronizaciÃ³n de datos se implementarÃ¡ " +
            "despuÃ©s, con autenticaciÃ³n y validaciÃ³n de permisos."
        ))
        content.addView(section("Estado del servidor"))
        content.addView(note(if (lanServerRunning) {
            "ACTIVO Â· Puerto $lanServerPort\nMantÃ©n Lili Shop abierta y el Samsung conectado a la red."
        } else {
            "DETENIDO Â· El servidor no estÃ¡ aceptando conexiones."
        }))
        if (lanServerRunning) {
            content.addView(button("Detener servidor local") {
                stopLanServer()
                showLanServerPanel()
            })
        } else {
            content.addView(button("Iniciar servidor local") {
                startLanServer()
                showLanServerPanel()
            })
        }
        content.addView(section("Direcciones de conexiÃ³n"))
        val addresses = getLocalIpv4Addresses()
        if (addresses.isEmpty()) {
            content.addView(note("No se detectÃ³ una direcciÃ³n IPv4 de la red. Conecta el Samsung al Wi-Fi o activa su punto de acceso y pulsa Actualizar.") )
        } else {
            for (ip in addresses) {
                val url = "http://$ip:$lanServerPort/health"
                content.addView(note(url))
                content.addView(button("Copiar direcciÃ³n") {
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Servidor Lili Shop", url))
                    toast("DirecciÃ³n copiada.")
                })
            }
        }
        content.addView(button("Actualizar direcciones") { showLanServerPanel() })
        content.addView(section("CÃ³mo se utilizarÃ¡"))
        content.addView(note(
            "1. Conecta los telÃ©fonos a la misma red Wi-Fi o al punto de acceso del Samsung.\n" +
            "2. Inicia el servidor desde este panel.\n" +
            "3. En la siguiente parte, la aplicaciÃ³n del trabajador probarÃ¡ la conexiÃ³n y " +
            "se establecerÃ¡ el intercambio seguro de datos.\n\n" +
            "Si sales de tu cuenta, cierras la aplicaciÃ³n o Android termina el proceso, " +
            "el servidor se detendrÃ¡. Esta primera versiÃ³n funciona mientras la aplicaciÃ³n " +
            "permanece abierta."
        ))
        content.addView(button("Volver al panel") { showHome() })
    }

    // --------------------------------------------------
    // CLIENTE LAN - ETAPA 9, PARTE 6
    // Solo comprueba el endpoint /health. No sincroniza ni modifica datos.
    // --------------------------------------------------

    private fun showLanConnectionTest() {
        val user = currentUser
        if (user == null || user.optString("role") != WORKER) {
            toast("Esta comprobaciÃ³n estÃ¡ disponible desde una cuenta de trabajador.")
            showHome()
            return
        }
        baseScreen("ConexiÃ³n con el Samsung", "Prueba inicial de la red local")
        content.addView(note(
            "Conecta este telÃ©fono a la misma red Wi-Fi o al punto de acceso del Samsung. " +
            "En el Samsung, la administradora debe abrir Lili Shop e iniciar el servidor local. " +
            "DespuÃ©s introduce la direcciÃ³n que aparece en el panel de la administradora."
        ))
        val savedAddress = prefs.getString("lan_server_address_v1", "") ?: ""
        val addressInput = EditText(this).apply {
            hint = "Ejemplo: http://192.168.1.10:8765/health"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(savedAddress)
            textSize = 16f
        }
        content.addView(addressInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        val resultView = TextView(this).apply {
            text = if (savedAddress.isBlank()) "TodavÃ­a no se ha probado ninguna direcciÃ³n." else "DirecciÃ³n guardada. Pulsa Probar conexiÃ³n para verificarla."
            textSize = 14f
            setTextColor(Color.DKGRAY)
            setPadding(0, 12, 0, 12)
        }
        content.addView(resultView)
        val testButton = button("Probar conexiÃ³n") {
            val raw = addressInput.text.toString().trim()
            val normalized = if (raw.startsWith("http://", true)) raw else "http://$raw"
            val uri = try { Uri.parse(normalized) } catch (_: Exception) { null }
            val host = uri?.host ?: ""
            val port = if (uri == null || uri.port == -1) lanServerPort else uri.port
            val path = uri?.path ?: "/health"
            if (host.isBlank() || port != lanServerPort || (path != "/health" && path != "/health/")) {
                resultView.text = "DirecciÃ³n no vÃ¡lida. Usa la direcciÃ³n completa que muestra el Samsung, con el puerto 8765 y la ruta /health."
                return@button
            }
            val fullAddress = "http://$host:$port/health"
            prefs.edit().putString("lan_server_address_v1", fullAddress).apply()
            addressInput.setText(fullAddress)
            resultView.text = "Probando conexiÃ³nâ¦"
            Thread({
                var message = "No se pudo conectar. Comprueba que ambos telÃ©fonos estÃ©n en la misma red y que el servidor del Samsung estÃ© iniciado."
                var success = false
                try {
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress(host, port), 4000)
                        socket.soTimeout = 4000
                        val request = "GET /health HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n"
                        socket.getOutputStream().write(request.toByteArray(StandardCharsets.UTF_8))
                        socket.getOutputStream().flush()
                        val response = socket.getInputStream().bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                        val separator = response.indexOf("\r\n\r\n")
                        val statusLine = response.substringBefore("\r\n")
                        val body = if (separator >= 0) response.substring(separator + 4).trim() else ""
                        val json = JSONObject(body)
                        success = statusLine.contains("200") &&
                            json.optString("status") == "ready" &&
                            json.optString("protocol") == "LILI_SYNC_1"
                        message = if (success) {
                            "CONEXIÃN CORRECTA. El Samsung respondiÃ³ y reconoce el protocolo LILI_SYNC_1. TodavÃ­a no se han transferido datos de inventario ni ventas."
                        } else {
                            "El telÃ©fono respondiÃ³, pero no se reconociÃ³ el servicio Lili Shop esperado. Verifica la direcciÃ³n y la versiÃ³n instalada."
                        }
                    }
                } catch (_: Exception) { }
                val finalMessage = message
                val finalSuccess = success
                handler.post {
                    if (currentUser?.optString("role") == WORKER) {
                        resultView.text = finalMessage
                        resultView.setTextColor(if (finalSuccess) 0xFF167A42.toInt() else 0xFFB3261E.toInt())
                    }
                }
            }, "LiliShop-LAN-Client-Test").start()
        }
        content.addView(testButton)
        content.addView(button("Copiar direcciÃ³n guardada") {
            val value = addressInput.text.toString().trim()
            if (value.isBlank()) toast("Primero introduce una direcciÃ³n.") else {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Servidor Lili Shop", value))
                toast("DirecciÃ³n copiada.")
            }
        })
        content.addView(note(
            "Esta prueba solo verifica la comunicaciÃ³n bÃ¡sica. No autoriza el telÃ©fono, " +
            "no descarga reservas y no sincroniza ventas. Esos pasos requieren autenticaciÃ³n " +
            "y un protocolo de intercambio que todavÃ­a no estÃ¡ implementado."
        ))
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun startLanServer() {
        if (!requireAdmin()) return
        if (lanServerRunning) {
            toast("El servidor local ya estÃ¡ activo.")
            return
        }
        try {
            val server = ServerSocket()
            server.reuseAddress = true
            server.bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), lanServerPort), 8)
            lanServerSocket = server
            lanServerRunning = true
            lanServerThread = Thread({
                while (lanServerRunning) {
                    var client: Socket? = null
                    try {
                        client = server.accept()
                        client.soTimeout = 3000
                        handleLanHealthRequest(client)
                    } catch (_: Exception) {
                        // La detenciÃ³n cierra el socket de escucha; errores de clientes no detienen el servidor.
                    } finally {
                        try { client?.close() } catch (_: Exception) { }
                    }
                }
            }, "LiliShop-LAN-Server").apply {
                isDaemon = true
                start()
            }
            logEvent(currentUser?.optString("username") ?: "", "IniciÃ³ el servidor local LAN en el puerto $lanServerPort")
            toast("Servidor local iniciado en el puerto $lanServerPort.")
        } catch (e: Exception) {
            lanServerRunning = false
            try { lanServerSocket?.close() } catch (_: Exception) { }
            lanServerSocket = null
            toast("No se pudo iniciar el servidor. Comprueba que el puerto $lanServerPort estÃ© libre y vuelve a intentar.")
        }
    }

    private fun stopLanServer() {
        val wasRunning = lanServerRunning
        lanServerRunning = false
        try { lanServerSocket?.close() } catch (_: Exception) { }
        lanServerSocket = null
        lanServerThread = null
        if (wasRunning) {
            val username = currentUser?.optString("username") ?: ""
            if (username.isNotBlank()) logEvent(username, "Detuvo el servidor local LAN")
        }
    }

    private fun handleLanHealthRequest(client: Socket) {
        try {
            val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            var headerCount = 0
            while (headerCount < 24) {
                val header = reader.readLine() ?: break
                if (header.isEmpty()) break
                headerCount++
            }
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0) ?: ""
            val path = parts.getOrNull(1) ?: ""
            val isHealth = path == "/health" || path == "/health/"
            val body: String
            val status: String
            if (isHealth && (method == "GET" || method == "HEAD")) {
                status = "200 OK"
                body = JSONObject().apply {
                    put("service", "Lili Shop LAN")
                    put("status", "ready")
                    put("protocol", "LILI_SYNC_1")
                    put("timestamp", System.currentTimeMillis())
                }.toString()
            } else {
                status = "404 Not Found"
                body = "{\"error\":\"not_found\"}"
            }
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            val responseBody = if (method == "HEAD") ByteArray(0) else bytes
            val headerText = "HTTP/1.1 $status\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n"
            val output: OutputStream = client.getOutputStream()
            output.write(headerText.toByteArray(StandardCharsets.UTF_8))
            output.write(responseBody)
            output.flush()
        } catch (_: Exception) {
            // Cliente desconectado o solicitud incompleta.
        }
    }

    private fun getLocalIpv4Addresses(): List<String> {
        val result = linkedSetOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                try {
                    if (!networkInterface.isUp || networkInterface.isLoopback) continue
                    val addresses = networkInterface.inetAddresses
                    while (addresses.hasMoreElements()) {
                        val address = addresses.nextElement()
                        if (address is Inet4Address && !address.isLoopbackAddress && !address.isLinkLocalAddress) {
                            val host = address.hostAddress ?: ""
                            val octets = host.split(".").mapNotNull { it.toIntOrNull() }
                            val privateLanAddress = octets.size == 4 && (
                                octets[0] == 10 ||
                                (octets[0] == 192 && octets[1] == 168) ||
                                (octets[0] == 172 && octets[1] in 16..31)
                            )
                            if (privateLanAddress) result.add(host)
                        }
                    }
                } catch (_: Exception) { }
            }
        } catch (_: Exception) { }
        return result.filter { it.isNotBlank() }.sorted()
    }

    private fun showDeviceIdentity() {
        val user = currentUser ?: return
        val deviceId = getOrCreateDeviceId()
        val currentLabel = prefs.getString(DEVICE_LABEL_KEY, "TelÃ©fono administrador") ?: "TelÃ©fono administrador"
        baseScreen("Identidad de este dispositivo", "Identificador para el registro de equipos")
        content.addView(note("Este identificador es Ãºnico para esta instalaciÃ³n. Si eres trabajador/a, compÃ¡rtelo con la administradora para que pueda registrar este telÃ©fono. Mostrar el ID no autoriza el equipo ni activa la sincronizaciÃ³n."))
        content.addView(section("IdentificaciÃ³n local"))
        content.addView(label("Identificador del dispositivo"))
        content.addView(note(deviceId))
        content.addView(button("Copiar identificador") {
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ID de dispositivo Lili Shop", deviceId))
            toast("Identificador copiado.")
        })
        val labelField = field("Nombre para identificar este telÃ©fono")
        labelField.setText(currentLabel)
        content.addView(label("Nombre del dispositivo"))
        content.addView(labelField)
        content.addView(button("Guardar nombre") {
            val value = labelField.text.toString().trim()
            if (value.length < 3 || value.length > 40) {
                toast("Escribe un nombre de entre 3 y 40 caracteres.")
                return@button
            }
            prefs.edit().putString(DEVICE_LABEL_KEY, value).apply()
            logEvent(user.optString("username"), "ActualizÃ³ el nombre de este dispositivo: $value")
            toast("Nombre del dispositivo guardado.")
        })
        content.addView(note("Estado local: identidad creada. La autorizaciÃ³n y la conexiÃ³n real con el telÃ©fono administrador todavÃ­a no estÃ¡n activas."))
        content.addView(button("Volver al panel") { showHome() })
    }

    // Registro local de telÃ©fonos. La autorizaciÃ³n todavÃ­a no se impone al inicio de sesiÃ³n:
    // esta pantalla prepara el inventario de dispositivos para el futuro servidor central.
    private fun readAuthorizedDevices(): JSONArray {
        return try {
            JSONArray(prefs.getString(AUTHORIZED_DEVICES_KEY, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
    }

    private fun saveAuthorizedDevices(devices: JSONArray) {
        prefs.edit().putString(AUTHORIZED_DEVICES_KEY, devices.toString()).apply()
    }

    private fun showAuthorizedDevices() {
        if (!requireAdmin()) return
        baseScreen("TelÃ©fonos registrados", "Registro local de dispositivos autorizados")
        content.addView(note("Para registrar un telÃ©fono trabajador: abre en ese telÃ©fono âVer ID de este telÃ©fono para registrarloâ, copia el identificador y anÃ³talo aquÃ­ junto con su nombre y usuario. Este registro queda guardado solo en el telÃ©fono administrador. TodavÃ­a no bloquea ni habilita conexiones de red."))
        content.addView(button("Registrar un telÃ©fono trabajador") { showAddAuthorizedDeviceDialog() })
        content.addView(section("Equipos registrados"))
        val devices = readAuthorizedDevices()
        if (devices.length() == 0) {
            content.addView(note("No hay telÃ©fonos trabajadores registrados todavÃ­a."))
        }
        for (i in 0 until devices.length()) {
            val item = devices.optJSONObject(i) ?: continue
            val active = item.optBoolean("authorized", false)
            val username = item.optString("username")
            val label = item.optString("label", "TelÃ©fono sin nombre")
            val id = item.optString("deviceId")
            content.addView(note("$label\nUsuario: @$username\nEstado: ${if (active) "Autorizado (registro local)" else "Revocado"}\nID: $id"))
            content.addView(button(if (active) "Revocar este telÃ©fono" else "Volver a autorizar este telÃ©fono") {
                val latest = readAuthorizedDevices()
                val current = latest.optJSONObject(i)
                if (current == null || current.optString("deviceId") != id) {
                    toast("La lista cambiÃ³. Actualiza la pantalla.")
                    showAuthorizedDevices()
                    return@button
                }
                current.put("authorized", !active)
                current.put("updatedAt", System.currentTimeMillis())
                saveAuthorizedDevices(latest)
                logEvent(currentUser?.optString("username") ?: "", "${if (active) "RevocÃ³" else "VolviÃ³ a autorizar"} el telÃ©fono $label ($username)")
                showAuthorizedDevices()
            })
        }
        content.addView(note("Seguridad: revocar aquÃ­ cambia el estado del registro local, pero aÃºn no desconecta un telÃ©fono ni impide que venda. Eso requiere el servidor central y la validaciÃ³n de autorizaciÃ³n en cada operaciÃ³n, que se implementarÃ¡n despuÃ©s."))
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showAddAuthorizedDeviceDialog() {
        if (!requireAdmin()) return
        val users = readUsers()
        val activeWorkers = mutableListOf<JSONObject>()
        for (i in 0 until users.length()) {
            val candidate = users.optJSONObject(i) ?: continue
            if (candidate.optString("role") == WORKER && candidate.optBoolean("active", true)) {
                activeWorkers.add(candidate)
            }
        }
        if (activeWorkers.isEmpty()) {
            toast("Primero debes crear y activar una cuenta de trabajador.")
            return
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 12, 28, 4)
        }
        val labelInput = EditText(this).apply { hint = "Nombre del telÃ©fono (ej. TelÃ©fono Ana)" }
        val usernameInput = EditText(this).apply { hint = "Usuario del trabajador (exacto)" }
        val idInput = EditText(this).apply {
            hint = "Pegar ID UUID del telÃ©fono trabajador"
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            setSingleLine(false)
        }
        panel.addView(labelInput)
        panel.addView(usernameInput)
        panel.addView(idInput)
        val workerNames = activeWorkers.joinToString(", ") { "@${it.optString("username")}" }
        AlertDialog.Builder(this)
            .setTitle("Registrar telÃ©fono")
            .setMessage("Cuentas activas: $workerNames\nEscribe el usuario exactamente como aparece en Trabajadores.")
            .setView(panel)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Registrar", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val deviceLabel = labelInput.text.toString().trim()
                        val workerUsername = usernameInput.text.toString().trim()
                        val deviceId = idInput.text.toString().trim().lowercase(Locale.ROOT)
                        val uuidPattern = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
                        if (deviceLabel.length !in 3..40 || !uuidPattern.matches(deviceId)) {
                            toast("Revisa el nombre (3 a 40 caracteres) y pega un ID UUID vÃ¡lido.")
                            return@setOnClickListener
                        }
                        val worker = activeWorkers.firstOrNull { it.optString("username").equals(workerUsername, true) }
                        if (worker == null) {
                            toast("El usuario no coincide con una cuenta activa de trabajador.")
                            return@setOnClickListener
                        }
                        val registry = readAuthorizedDevices()
                        for (index in 0 until registry.length()) {
                            val existing = registry.optJSONObject(index) ?: continue
                            if (existing.optString("deviceId") == deviceId) {
                                toast("Ese telÃ©fono ya estÃ¡ registrado. No se duplicÃ³.")
                                return@setOnClickListener
                            }
                        }
                        registry.put(JSONObject().apply {
                            put("deviceId", deviceId)
                            put("label", deviceLabel)
                            put("username", worker.optString("username"))
                            put("authorized", true)
                            put("createdAt", System.currentTimeMillis())
                            put("updatedAt", System.currentTimeMillis())
                        })
                        saveAuthorizedDevices(registry)
                        logEvent(currentUser?.optString("username") ?: "", "RegistrÃ³ y autorizÃ³ localmente $deviceLabel para ${worker.optString("username")}")
                        dialog.dismiss()
                        toast("TelÃ©fono aÃ±adido al registro local.")
                        showAuthorizedDevices()
                    }
                }
                dialog.show()
            }
    }

    // --------------------------------------------------
    // RESERVAS DE INVENTARIO POR DISPOSITIVO (REGISTRO LOCAL)
    // --------------------------------------------------

    private fun readInventoryReservations(): JSONArray {
        return try {
            JSONArray(prefs.getString(INVENTORY_RESERVATIONS_KEY, "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
    }

    private fun saveInventoryReservations(reservations: JSONArray) {
        prefs.edit().putString(INVENTORY_RESERVATIONS_KEY, reservations.toString()).apply()
    }

    private fun authorizedDeviceById(deviceId: String): JSONObject? {
        val devices = readAuthorizedDevices()
        for (i in 0 until devices.length()) {
            val device = devices.optJSONObject(i) ?: continue
            if (device.optString("deviceId") == deviceId && device.optBoolean("authorized", false)) return device
        }
        return null
    }

    private fun reservedQuantity(productId: String, exceptDeviceId: String? = null): Int {
        val reservations = readInventoryReservations()
        var total = 0
        for (i in 0 until reservations.length()) {
            val item = reservations.optJSONObject(i) ?: continue
            if (item.optString("productId") != productId) continue
            if (exceptDeviceId != null && item.optString("deviceId") == exceptDeviceId) continue
            if (authorizedDeviceById(item.optString("deviceId")) == null) continue
            total += item.optInt("quantity", 0).coerceAtLeast(0)
        }
        return total
    }

    private fun quantityReservedForDevice(productId: String, deviceId: String): Int {
        val reservations = readInventoryReservations()
        for (i in 0 until reservations.length()) {
            val item = reservations.optJSONObject(i) ?: continue
            if (item.optString("productId") == productId && item.optString("deviceId") == deviceId) {
                return item.optInt("quantity", 0).coerceAtLeast(0)
            }
        }
        return 0
    }

    private fun showInventoryReservations() {
        if (!requireAdmin()) return
        baseScreen("AsignaciÃ³n de existencias", "Reserva cantidades por telÃ©fono trabajador")
        content.addView(note("La administradora distribuye las unidades disponibles entre los telÃ©fonos autorizados. La suma de reservas activas no puede superar la existencia registrada. El punto de venta aplica el lÃ­mite cuando la autorizaciÃ³n y la reserva estÃ¡n presentes en el dispositivo vendedor. Esta pantalla aÃºn no envÃ­a esos datos a otros telÃ©fonos: falta implementar el transporte y la sincronizaciÃ³n."))
        val devices = readAuthorizedDevices()
        val activeDevices = mutableListOf<JSONObject>()
        for (i in 0 until devices.length()) {
            val item = devices.optJSONObject(i) ?: continue
            if (item.optBoolean("authorized", false)) activeDevices.add(item)
        }
        if (activeDevices.isEmpty()) {
            content.addView(note("No hay telÃ©fonos autorizados. Primero registra y autoriza los telÃ©fonos de los trabajadores."))
        }
        val products = readProducts()
        if (products.length() == 0) {
            content.addView(note("No hay productos registrados para asignar."))
        }
        content.addView(section("Existencias y reservas"))
        for (i in 0 until products.length()) {
            val product = products.optJSONObject(i) ?: continue
            val productId = product.optString("id")
            val stock = product.optInt("stock", 0).coerceAtLeast(0)
            val reserved = reservedQuantity(productId)
            val available = (stock - reserved).coerceAtLeast(0)
            content.addView(note("${product.optString("name")}\nCÃ³digo: ${product.optString("code").ifBlank { "Sin cÃ³digo" }}\nExistencia total: $stock Â· Reservado en telÃ©fonos activos: $reserved Â· Sin asignar: $available"))
            if (reserved > stock) {
                content.addView(note("ATENCIÃN: las reservas superan la existencia actual. Revisa las asignaciones antes de continuar."))
            }
            for (device in activeDevices) {
                val deviceId = device.optString("deviceId")
                val deviceLabel = device.optString("label", "TelÃ©fono sin nombre")
                val username = device.optString("username")
                val assigned = quantityReservedForDevice(productId, deviceId)
                content.addView(button("$deviceLabel (@$username): $assigned asignadas Â· Ajustar") {
                    showReservationQuantityDialog(productId, deviceId)
                })
            }
        }
        content.addView(section("Reglas de asignaciÃ³n") )
        content.addView(note("â¢ Las reservas no descuentan fÃ­sicamente el inventario general.\nâ¢ Las unidades reservadas para un telÃ©fono no se consideran disponibles para asignar a otro.\nâ¢ Si se revoca un telÃ©fono, sus reservas dejan de contar como reservas activas, pero el registro se conserva.\nâ¢ TodavÃ­a no se bloquean ventas ni se sincronizan cantidades entre telÃ©fonos."))
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showReservationQuantityDialog(productId: String, deviceId: String) {
        if (!requireAdmin()) return
        val device = authorizedDeviceById(deviceId)
        if (device == null) {
            toast("Este telÃ©fono no estÃ¡ autorizado. Actualiza la lista.")
            showInventoryReservations()
            return
        }
        val products = readProducts()
        val productIndex = findProductIndex(products, productId)
        val product = if (productIndex >= 0) products.optJSONObject(productIndex) else null
        if (product == null) {
            toast("El producto ya no existe.")
            showInventoryReservations()
            return
        }
        val current = quantityReservedForDevice(productId, deviceId)
        val stock = product.optInt("stock", 0).coerceAtLeast(0)
        val otherReserved = reservedQuantity(productId, deviceId)
        val maximum = (stock - otherReserved).coerceAtLeast(0)
        val input = EditText(this).apply {
            hint = "Cantidad entera (0 para liberar)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(current.toString())
            setSelection(text.length)
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 12, 28, 4)
            addView(note("Producto: ${product.optString("name")}\nTelÃ©fono: ${device.optString("label")} (@${device.optString("username")})\nExistencia: $stock Â· Reservado para otros telÃ©fonos: $otherReserved\nMÃ¡ximo asignable a este telÃ©fono: $maximum"))
            addView(input)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Ajustar unidades asignadas")
            .setView(panel)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = input.text.toString().trim()
                val quantity = raw.toIntOrNull()
                if (quantity == null || quantity < 0) {
                    toast("Escribe una cantidad entera igual o mayor que cero.")
                    return@setOnClickListener
                }
                if (quantity > maximum) {
                    toast("No puedes asignar mÃ¡s de $maximum unidades. Revisa las reservas de otros telÃ©fonos.")
                    return@setOnClickListener
                }
                val latestDevice = authorizedDeviceById(deviceId)
                if (latestDevice == null) {
                    toast("El telÃ©fono fue revocado. No se guardÃ³ la asignaciÃ³n.")
                    dialog.dismiss()
                    showInventoryReservations()
                    return@setOnClickListener
                }
                val latestProducts = readProducts()
                val latestIndex = findProductIndex(latestProducts, productId)
                val latestProduct = if (latestIndex >= 0) latestProducts.optJSONObject(latestIndex) else null
                if (latestProduct == null) {
                    toast("El producto ya no existe. No se guardÃ³ la asignaciÃ³n.")
                    dialog.dismiss()
                    showInventoryReservations()
                    return@setOnClickListener
                }
                val latestStock = latestProduct.optInt("stock", 0).coerceAtLeast(0)
                val latestOtherReserved = reservedQuantity(productId, deviceId)
                val latestMaximum = (latestStock - latestOtherReserved).coerceAtLeast(0)
                if (quantity > latestMaximum) {
                    toast("La existencia o las reservas cambiaron. MÃ¡ximo actual: $latestMaximum.")
                    dialog.dismiss()
                    showInventoryReservations()
                    return@setOnClickListener
                }
                val reservations = readInventoryReservations()
                var found = false
                for (i in 0 until reservations.length()) {
                    val entry = reservations.optJSONObject(i) ?: continue
                    if (entry.optString("productId") == productId && entry.optString("deviceId") == deviceId) {
                        entry.put("quantity", quantity)
                        entry.put("username", latestDevice.optString("username"))
                        entry.put("label", latestDevice.optString("label"))
                        entry.put("updatedAt", System.currentTimeMillis())
                        entry.put("updatedBy", currentUser?.optString("username") ?: "")
                        found = true
                        break
                    }
                }
                if (!found) {
                    reservations.put(JSONObject().apply {
                        put("productId", productId)
                        put("deviceId", deviceId)
                        put("username", latestDevice.optString("username"))
                        put("label", latestDevice.optString("label"))
                        put("quantity", quantity)
                        put("createdAt", System.currentTimeMillis())
                        put("updatedAt", System.currentTimeMillis())
                        put("updatedBy", currentUser?.optString("username") ?: "")
                    })
                }
                saveInventoryReservations(reservations)
                logEvent(currentUser?.optString("username") ?: "", "AsignÃ³ $quantity unidades de ${latestProduct.optString("name")} a ${latestDevice.optString("label")} (${latestDevice.optString("username")})")
                dialog.dismiss()
                toast("AsignaciÃ³n guardada en el telÃ©fono administrador.")
                showInventoryReservations()
            }
        }
        dialog.show()
    }

    private fun showHome() {
        val user = currentUser ?: run {
            showLogin()
            return
        }
        expireDelegationIfNeeded(user)

        val ownerAdmin = user.optString("role") == ADMIN
        val delegated = isTemporaryDelegateActive(user)
        val storeManager = ownerAdmin || delegated
        val displayName = user.optString("displayName", user.optString("username"))
        val users = readUsers()
        val products = readProducts()
        var activeWorkers = 0
        for (i in 0 until users.length()) {
            val item = users.optJSONObject(i) ?: continue
            if (item.optString("role") == WORKER && item.optBoolean("active", true)) activeWorkers++
        }

        baseScreen(
            if (ownerAdmin) "Panel de administraciÃ³n" else if (delegated) "AdministraciÃ³n temporal" else "Panel de trabajadores",
            "Bienvenido/a, $displayName Â· ${if (ownerAdmin) "Administradora" else if (delegated) "Encargada temporal" else "Trabajador/a"}"
        )
        addBrandLogo()

        if (storeManager) {
            content.addView(note(if (delegated) {
                "DelegaciÃ³n temporal activa hasta ${formatDateTime(user.optLong("temporaryAdminUntil"))}. Tus acciones quedan registradas. No puedes modificar permisos permanentes ni la cuenta principal."
            } else {
                "Acceso principal de administraciÃ³n de Lili Shop."
            }))

            content.addView(section("Resumen de la tienda"))
            addDashboardCard("Productos registrados", products.length().toString(), "Abrir inventario") { showInventory() }
            addDashboardCard("Trabajadores activos", activeWorkers.toString(), "Ver personal") {
                if (ownerAdmin) showWorkers()
                else showModulePending("Personal", "La encargada temporal puede consultar la operaciÃ³n, pero la creaciÃ³n de cuentas y los permisos permanentes siguen reservados a la administradora principal.")
            }

            content.addView(section("Productos e inventario"))
            addDashboardCard("Inventario, pacas y precios", "Consulta existencias, lotes y precios disponibles en el inventario.", "Abrir inventario") { showInventory() }
            addDashboardCard("Registrar producto", "AÃ±ade un artÃ­culo al catÃ¡logo de la tienda.", "Registrar") { showProductForm() }
            addDashboardCard("Asignar existencias a trabajadores", "Reserva cantidades para los telÃ©fonos autorizados.", "Administrar reservas") {
                if (ownerAdmin) showInventoryReservations()
                else showModulePending("Reservas de inventario", "La administraciÃ³n temporal no modifica autorizaciones permanentes de dispositivos.")
            }

            content.addView(section("Ventas y caja"))
            addDashboardCard("Punto de venta", "Registra ventas y aplica las reglas de descuento autorizadas.", "Abrir ventas") { showPointOfSale() }
            addDashboardCard("Historial de ventas", "Consulta las operaciones registradas en este telÃ©fono.", "Ver historial") { showSalesHistory() }
            addDashboardCard("Caja y cierres", "Control de sesiones, movimientos y conciliaciones recibidas.", "Abrir caja") { showCashManagement() }

            content.addView(section("Finanzas y resultados"))
            addDashboardCard("Resumen econÃ³mico", "Consulta los importes registrados y las limitaciones de los datos disponibles.", "Ver resumen") { showFinancialSummary() }
            addDashboardCard("Gastos de operaciÃ³n", "Registra alquiler, servicios, transporte y otros gastos.", "Registrar gasto") { showFinanceRecordForm("EXPENSE") }
            addDashboardCard("Salarios y comisiones", "Configura condiciones individuales y liquida pagos pendientes.", "Administrar remuneraciÃ³n") { showCompensationCenter() }
            addDashboardCard("Impuestos y obligaciones", "Registra los pagos de impuestos efectuados.", "Registrar impuesto") { showFinanceRecordForm("TAX") }
            addDashboardCard("Inversiones y aportes", "Registra aportes de capital y movimientos de inversiÃ³n.", "Registrar inversiÃ³n") { showFinanceRecordForm("INVESTMENT") }
            addDashboardCard("Historial financiero", "Revisa los movimientos financieros guardados en este dispositivo.", "Ver historial") { showFinanceHistory() }
            addDashboardCard("Tasa de cambio USD/CUP", "Configura la tasa vigente y consulta su historial. Cada paca conservarÃ¡ la tasa de su compra.", "Administrar tasa") { showExchangeRateManagement() }
            addDashboardCard("Informes y estadÃ­sticas", "Consulta los informes generales del perÃ­odo.", "Ver informes") { showReports(30) }

            content.addView(section("Personal y permisos"))
            addDashboardCard("Trabajadores, permisos y delegaciones", "Administra cuentas y accesos individuales.", "Administrar personal") {
                if (ownerAdmin) showWorkers()
                else showModulePending("Personal y permisos", "La encargada temporal no puede modificar permisos permanentes ni crear cuentas.")
            }
            addDashboardCard("Descuentos y promociones", "Define reglas que podrÃ¡n aplicar los trabajadores autorizados.", "Administrar descuentos") { showDiscountManagement() }

            content.addView(section("Seguridad e intercambio"))
            addDashboardCard("Copias de seguridad", "Crea o restaura copias cifradas de los datos locales.", "Administrar copias") { showBackupManagement() }
            addDashboardCard("Registro de actividad", "Consulta los eventos registrados en este dispositivo.", "Ver actividad") { showAccessLog() }
            if (ownerAdmin) {
                addDashboardCard("Dispositivos autorizados", "Registra y administra los telÃ©fonos de los trabajadores.", "Administrar dispositivos") { showAuthorizedDevices() }
                addDashboardCard("ConexiÃ³n local", "Inicia el servicio local y comprueba la disponibilidad de la red.", "Configurar conexiÃ³n") { showLanServerPanel() }
            }
            addDashboardCard("Intercambio de datos", "Prepara o importa paquetes cifrados segÃºn los permisos y el destinatario.", "Abrir intercambio") { showUnifiedTransferCenter() }
        } else {
            val assigned = user.optJSONArray("permissions") ?: JSONArray()
            content.addView(note("Solo se muestran las funciones autorizadas para tu cuenta. No tienes acceso a costos, gastos, inversiones, mÃ¡rgenes ni ganancias internas."))
            content.addView(section("Mis mÃ³dulos autorizados"))
            var shown = 0

            // Inventario y precios comparten actualmente la misma pantalla; se muestran una sola vez.
            val canInventory = contains(assigned, INVENTORY)
            val canPrices = contains(assigned, PRICE)
            if (canInventory || canPrices) {
                shown++
                addDashboardCard(
                    if (canInventory && canPrices) "Inventario y precios de venta" else if (canInventory) "Inventario autorizado" else "Consulta de precios",
                    "Consulta los artÃ­culos y la informaciÃ³n permitida para tu dispositivo.",
                    "Abrir catÃ¡logo"
                ) { showInventory() }
            }
            if (contains(assigned, SALES)) {
                shown++
                addDashboardCard("Punto de venta", "Registra ventas dentro de las cantidades autorizadas.", "Abrir ventas") { showPointOfSale() }
            }
            if (contains(assigned, "MY_SALES")) {
                shown++
                addDashboardCard("Mis ventas y comisiones", "Consulta Ãºnicamente tus propias ventas. Las comisiones se mostrarÃ¡n cuando la administradora configure sus reglas.", "Ver mis ventas") { showMySales() }
            }
            if (contains(assigned, DISCOUNTS)) {
                shown++
                addDashboardCard("Descuentos autorizados", "Las reglas se crean desde la administraciÃ³n; aquÃ­ solo se aplican durante una venta.", "Consultar en ventas") { showPointOfSale() }
            }
            if (shown == 0) {
                content.addView(note("Tu cuenta todavÃ­a no tiene mÃ³dulos asignados. Solicita a la administradora que configure tus permisos."))
            }

            content.addView(section("Dispositivo e intercambio"))
            addDashboardCard("IdentificaciÃ³n del telÃ©fono", "Muestra el identificador necesario para que la administradora registre este dispositivo.", "Ver identificaciÃ³n") { showDeviceIdentity() }
            addDashboardCard("ConexiÃ³n con la administradora", "Comprueba si el servidor local del telÃ©fono administrador responde.", "Probar conexiÃ³n") { showLanConnectionTest() }
            if (hasPermission(user, SALES)) {
                addDashboardCard("Intercambio de datos", "Prepara los registros autorizados para enviarlos a la administradora.", "Abrir intercambio") { showUnifiedTransferCenter() }
            }
        }

        content.addView(section("Mi cuenta"))
        addDashboardCard("Seguridad de la cuenta", "Cambia tu contraseÃ±a o cierra la sesiÃ³n actual.", "Cambiar contraseÃ±a") { changeOwnPassword() }
        content.addView(button("Cerrar sesiÃ³n") {
            if (user.optString("role") == ADMIN) stopLanServer()
            logEvent(user.optString("username"), "CerrÃ³ sesiÃ³n")
            salesCart.clear()
            selectedDiscountId = ""
            posSearchQuery = ""
            currentUser = null
            handler.removeCallbacks(idleTimeout)
            showLogin()
        })
        content.addView(note("Los datos se guardan localmente en este telÃ©fono. La conexiÃ³n LAN y los paquetes de intercambio son mecanismos distintos; la transferencia debe validarse en ambos dispositivos antes de considerarse sincronizada."))
        scheduleIdleTimeout()
    }

    private fun addDashboardCard(
        title: String,
        description: String,
        actionLabel: String,
        action: () -> Unit
    ) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 14, 16, 14)
            setBackgroundColor(0xFFFFFFFF.toInt())
        }
        card.addView(TextView(this).apply {
            text = title
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF9C174F.toInt())
        })
        card.addView(TextView(this).apply {
            text = description
            textSize = 14f
            setTextColor(0xFF59434E.toInt())
            setPadding(0, 6, 0, 4)
        })
        card.addView(button(actionLabel, action))
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = 12
        }
        content.addView(card, params)
    }

    private fun showModulePending(title: String, description: String) {
        baseScreen(title, "MÃ³dulo previsto en el plan de desarrollo")
        content.addView(note(description))
        content.addView(note(
            "Este acceso no muestra cifras inventadas ni datos de otros mÃ³dulos. " +
            "Se activarÃ¡ cuando su tarea correspondiente estÃ© implementada y probada."
        ))
        content.addView(button("Volver al panel") { showHome() })
    }

    // --------------------------------------------------
    // VENTAS Y PUNTO DE VENTA
    // --------------------------------------------------

    private fun readSales(): JSONArray = try {
        JSONArray(prefs.getString(SALES_KEY, "[]"))
    } catch (_: Exception) { JSONArray() }

    // Los registros antiguos no tenÃ­an paymentStatus: se consideran histÃ³ricos confirmados.
    // Las ventas nuevas por transferencia/otros medios esperan confirmaciÃ³n administrativa.
    private fun isPaymentConfirmed(sale: JSONObject): Boolean =
        !sale.has("paymentStatus") || sale.optString("paymentStatus") == "CONFIRMED"

    private fun paymentStatusLabel(sale: JSONObject): String = when {
        isPaymentConfirmed(sale) -> "PAGO CONFIRMADO"
        sale.optString("paymentStatus") == "REFUND_PENDING" -> "REEMBOLSO PENDIENTE"
        sale.optString("paymentStatus") == "REFUNDED" -> "REEMBOLSADO"
        sale.optString("paymentStatus") == "CANCELLED" -> "PAGO CANCELADO"
        else -> "PAGO PENDIENTE DE VERIFICACIÃN"
    }

    private fun findProductIndex(products: JSONArray, id: String): Int =
        (0 until products.length()).firstOrNull { products.optJSONObject(it)?.optString("id") == id } ?: -1

    /**
     * Cantidad que puede vender esta sesiÃ³n en este dispositivo.
     * En el telÃ©fono administrador se excluyen las unidades reservadas a trabajadores.
     * En un telÃ©fono trabajador se exige autorizaciÃ³n local y una reserva recibida.
     * Las ventas del propio dispositivo se descuentan de su reserva.
     */
    private fun availableQuantityForCurrentDevice(productId: String, totalStock: Int): Int {
        val user = currentUser ?: return 0
        val stock = totalStock.coerceAtLeast(0)
        if (user.optString("role") == ADMIN) {
            return (stock - reservedQuantity(productId)).coerceAtLeast(0)
        }
        val deviceId = getOrCreateDeviceId()
        val device = authorizedDeviceById(deviceId) ?: return 0
        if (!device.optString("username").equals(user.optString("username"), true)) return 0
        val assigned = quantityReservedForDevice(productId, deviceId)
        val sold = readDeviceSoldQuantities().optInt(productId, 0).coerceAtLeast(0)
        return minOf(stock, (assigned - sold).coerceAtLeast(0))
    }

    private fun readDeviceSoldQuantities(): JSONObject {
        return try {
            JSONObject(prefs.getString(DEVICE_SOLD_QUANTITIES_KEY, "{}") ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun showPointOfSale() {
        val user = currentUser ?: run { showLogin(); return }
        if (!hasPermission(user, SALES)) { toast("Tu cuenta no tiene permiso para realizar ventas."); showHome(); return }
        baseScreen("Punto de venta", "Solo puedes vender existencias disponibles para este telÃ©fono")
        if (user.optString("role") != ADMIN && authorizedDeviceById(getOrCreateDeviceId()) == null) {
            content.addView(note("Este telÃ©fono aÃºn no tiene una autorizaciÃ³n y asignaciÃ³n recibidas. No podrÃ¡s vender hasta que la administradora lo registre y se sincronicen sus datos."))
        }
        val products = readProducts()
        val available = (0 until products.length()).mapNotNull { products.optJSONObject(it) }
            .filter { availableQuantityForCurrentDevice(it.optString("id"), it.optInt("stock", 0)) > 0 }
            .filter { posSearchQuery.isBlank() || it.optString("name").contains(posSearchQuery, true) || it.optString("code").contains(posSearchQuery, true) }
            .sortedBy { it.optString("name").lowercase(Locale.ROOT) }
        val searchField = field("Buscar por nombre o cÃ³digo")
        searchField.setText(posSearchQuery)
        content.addView(searchField)
        content.addView(button("Buscar") { posSearchQuery = searchField.text.toString().trim(); showPointOfSale() })
        if (posSearchQuery.isNotBlank()) content.addView(button("Limpiar bÃºsqueda") { posSearchQuery = ""; showPointOfSale() })
        content.addView(section("Productos disponibles"))
        if (available.isEmpty()) content.addView(note("No hay productos con existencias disponibles."))
        for (p in available) {
            val id = p.optString("id")
            val sellable = availableQuantityForCurrentDevice(id, p.optInt("stock", 0))
            content.addView(note("${p.optString("name")}\nCÃ³digo: ${p.optString("code").ifBlank { "Sin cÃ³digo" }} Â· ${p.optString("category")}\nUnidades disponibles para este telÃ©fono: $sellable Â· Precio: ${money(p.optDouble("price", 0.0))} USD"))
            content.addView(button("AÃ±adir al carrito") {
                val latest = readProducts(); val index = findProductIndex(latest, id)
                if (index < 0) { toast("El producto ya no estÃ¡ disponible."); showPointOfSale(); return@button }
                val stock = latest.optJSONObject(index)?.optInt("stock", 0) ?: 0
                val sellable = availableQuantityForCurrentDevice(id, stock)
                val next = (salesCart[id] ?: 0) + 1
                if (next > sellable) toast("No tienes unidades asignadas disponibles en este telÃ©fono. Sincroniza o solicita una nueva asignaciÃ³n.") else salesCart[id] = next
                showPointOfSale()
            })
        }
        content.addView(section("Carrito de compra"))
        val latestProducts = readProducts()
        var total = 0.0
        if (salesCart.isEmpty()) content.addView(note("El carrito estÃ¡ vacÃ­o."))
        else {
            for (id in salesCart.keys.toList()) {
                val index = findProductIndex(latestProducts, id)
                val p = if (index >= 0) latestProducts.optJSONObject(index) else null
                if (p == null) { salesCart.remove(id); continue }
                val qty = salesCart[id] ?: 0
                val lineTotal = p.optDouble("price", 0.0) * qty
                total += lineTotal
                content.addView(note("${p.optString("name")}\nCantidad: $qty Â· Importe: ${money(lineTotal)} USD"))
                val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                actions.addView(button("â") { val n = (salesCart[id] ?: 0) - 1; if (n <= 0) salesCart.remove(id) else salesCart[id] = n; showPointOfSale() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                actions.addView(button("+") { val all = readProducts(); val ix = findProductIndex(all, id); val stock = if (ix >= 0) all.optJSONObject(ix)?.optInt("stock", 0) ?: 0 else 0; val limit = availableQuantityForCurrentDevice(id, stock); val n = (salesCart[id] ?: 0) + 1; if (n > limit) toast("No tienes mÃ¡s unidades asignadas disponibles.") else salesCart[id] = n; showPointOfSale() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                actions.addView(button("Quitar") { salesCart.remove(id); showPointOfSale() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                content.addView(actions)
            }
            content.addView(note("TOTAL A COBRAR: ${money(total)} USD"))
            content.addView(button("Confirmar venta y cobrar") { choosePaymentMethod() })
            content.addView(button("Vaciar carrito") { salesCart.clear(); showPointOfSale() })
        }
        content.addView(button("Volver al panel") { salesCart.clear(); posSearchQuery = ""; showHome() })
    }

    private fun choosePaymentMethod() {
        if (salesCart.isEmpty()) { toast("El carrito estÃ¡ vacÃ­o."); return }
        val user = currentUser ?: run { showLogin(); return }
        val rules = eligibleDiscountRules(user, salesCart, readProducts())
        val labels = mutableListOf("Sin descuento")
        val eligible = mutableListOf<JSONObject?>()
        eligible.add(null)
        for (i in 0 until rules.length()) {
            val rule = rules.optJSONObject(i) ?: continue
            labels.add("${rule.optString("name")} Â· ${discountValueLabel(rule)}")
            eligible.add(rule)
        }
        var selected = 0
        AlertDialog.Builder(this).setTitle("Descuento autorizado")
            .setSingleChoiceItems(labels.toTypedArray(), 0) { _, which -> selected = which }
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Continuar") { _, _ ->
                val chosen = eligible.getOrNull(selected)
                selectedDiscountId = chosen?.optString("id").orEmpty()
                choosePaymentMethodAfterDiscount(chosen)
            }.show()
    }

    private fun choosePaymentMethodAfterDiscount(rule: JSONObject?) {
        val methods = arrayOf("Efectivo", "Transferencia", "Otro")
        var selected = 0
        val preview = if (rule == null) "Sin descuento aplicado." else {
            val calc = calculateDiscount(salesCart.entries.toList(), readProducts(), rule)
            "PromociÃ³n: ${rule.optString("name")}\nSubtotal: ${money(calc.optDouble("subtotal"))} USD\nDescuento: ${money(calc.optDouble("discountAmount"))} USD\nTotal: ${money(calc.optDouble("total"))} USD"
        }
        AlertDialog.Builder(this).setTitle("MÃ©todo de pago")
            .setMessage("$preview\n\nImportante: el efectivo se registra en caja. Transferencia y Otro quedan pendientes hasta que la administradora verifique el ingreso y confirme el pago.")
            .setSingleChoiceItems(methods, selected) { _, which -> selected = which }
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Registrar venta") { _, _ -> completeSale(methods[selected], rule) }.show()
    }

    private fun completeSale(paymentMethod: String, discountRule: JSONObject? = null) {
        val user = currentUser ?: run { showLogin(); return }
        if (!hasPermission(user, SALES)) { toast("No tienes permiso para completar ventas."); return }
        if (salesCart.isEmpty()) { toast("El carrito estÃ¡ vacÃ­o."); return }
        if (discountRule != null) {
            val stillEligible = eligibleDiscountRules(user, salesCart, readProducts())
            val valid = (0 until stillEligible.length()).any { stillEligible.optJSONObject(it)?.optString("id") == discountRule.optString("id") }
            if (!valid) {
                toast("La promociÃ³n ya no estÃ¡ vigente o tu cuenta no estÃ¡ autorizada. Revisa el carrito.")
                showPointOfSale()
                return
            }
        }
        val sessions = readCashSessions()
        val openCash = if (paymentMethod == "Efectivo") currentOpenCashSession(sessions) else null
        if (paymentMethod == "Efectivo" && openCash == null) {
            AlertDialog.Builder(this).setTitle("Caja no abierta")
                .setMessage("Para aceptar un pago en efectivo, la administradora debe abrir primero la caja. La venta no se ha registrado y el inventario no ha cambiado.")
                .setPositiveButton("Ir a caja") { _, _ -> showCashManagement() }
                .setNegativeButton("Volver", null).show()
            return
        }
        val products = readProducts(); val sales = readSales(); val items = JSONArray()
        val lines = salesCart.entries.toList()
        val deviceSoldQuantities = readDeviceSoldQuantities()
        for ((id, quantity) in lines) {
            val index = findProductIndex(products, id)
            val p = if (index >= 0) products.optJSONObject(index) else null
            val stock = p?.optInt("stock", 0) ?: 0
            val availableForThisDevice = if (p == null) 0 else availableQuantityForCurrentDevice(id, stock)
            if (p == null || quantity <= 0 || quantity > availableForThisDevice) {
                toast("La cantidad supera las unidades asignadas o disponibles en este telÃ©fono. La venta no se guardÃ³.")
                showPointOfSale()
                return
            }
        }
        val now = System.currentTimeMillis(); val saleId = "V-$now-${(0..999).random()}"
        val discountCalculation = calculateDiscount(lines, products, discountRule)
        val subtotal = discountCalculation.optDouble("subtotal", 0.0)
        val discountAmount = discountCalculation.optDouble("discountAmount", 0.0)
        val total = discountCalculation.optDouble("total", subtotal)
        val itemDiscounts = discountCalculation.optJSONObject("itemDiscounts") ?: JSONObject()
        for ((id, quantity) in lines) {
            val index = findProductIndex(products, id); val p = products.optJSONObject(index) ?: continue
            val unitPrice = p.optDouble("price", 0.0); val lineSubtotal = unitPrice * quantity
            val lineDiscount = itemDiscounts.optDouble(id, 0.0)
            val lineTotal = (lineSubtotal - lineDiscount).coerceAtLeast(0.0)
            val unitCost = p.optDouble("cost", 0.0).coerceAtLeast(0.0)
            items.put(JSONObject().apply { put("productId", id); put("name", p.optString("name")); put("code", p.optString("code")); put("quantity", quantity); put("unitPrice", unitPrice); put("unitCost", unitCost); put("lineCost", unitCost * quantity); put("lineSubtotal", lineSubtotal); put("discountAmount", lineDiscount); put("lineTotal", lineTotal) })
            p.put("stock", p.optInt("stock", 0) - quantity)
            if (user.optString("role") != ADMIN) {
                deviceSoldQuantities.put(id, deviceSoldQuantities.optInt(id, 0) + quantity)
            }
            val movements = p.optJSONArray("stockMovements") ?: JSONArray()
            movements.put(JSONObject().apply { put("type", "SALE"); put("saleId", saleId); put("quantity", -quantity); put("timestamp", now); put("username", user.optString("username")) })
            p.put("stockMovements", movements); p.put("updatedAt", now)
        }
        sales.put(JSONObject().apply {
            put("id", saleId); put("timestamp", now); put("sellerUsername", user.optString("username"))
            put("sellerName", user.optString("displayName", user.optString("username"))); put("items", items)
            put("deviceId", getOrCreateDeviceId())
            put("subtotal", subtotal); put("discountAmount", discountAmount); put("total", total)
            put("currency", "USD"); put("paymentMethod", paymentMethod); put("status", "COMPLETED")
            put("paymentStatus", if (paymentMethod == "Efectivo") "CONFIRMED" else "PENDING")
            put("paymentReference", "")
            if (discountRule != null && discountAmount > 0.0) {
                put("discountId", discountRule.optString("id")); put("discountName", discountRule.optString("name"))
                put("discountType", discountRule.optString("type")); put("discountValue", discountRule.optDouble("value"))
            }
            if (openCash != null) put("cashSessionId", openCash.optString("id"))
        })
        val editor = prefs.edit()
            .putString(PRODUCTS_KEY, products.toString())
            .putString(SALES_KEY, sales.toString())
        if (user.optString("role") != ADMIN) {
            editor.putString(DEVICE_SOLD_QUANTITIES_KEY, deviceSoldQuantities.toString())
        }
        if (paymentMethod == "Efectivo" && openCash != null) {
            val cashMovements = readCashMovements()
            cashMovements.put(JSONObject().apply {
                put("id", "CM-$now-SALE"); put("sessionId", openCash.optString("id")); put("type", "SALE")
                put("amount", total); put("note", "Venta $saleId"); put("saleId", saleId)
                put("timestamp", now); put("username", user.optString("username"))
            })
            editor.putString(CASH_MOVEMENTS_KEY, cashMovements.toString())
        }
        // Venta, existencias y entrada de efectivo se guardan en una sola confirmaciÃ³n local.
        val saved = editor.commit()
        if (!saved) { toast("No se pudo guardar la venta. No se confirmÃ³ el cobro."); return }
        salesCart.clear(); selectedDiscountId = ""
        val paymentPending = paymentMethod != "Efectivo"
        logEvent(user.optString("username"), "RegistrÃ³ venta $saleId por ${money(total)} USD; descuento ${money(discountAmount)} USD; pago $paymentMethod${if (paymentPending) " pendiente de verificaciÃ³n" else " confirmado en efectivo"}")
        val savedSale = readSales().let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it) }.lastOrNull { it.optString("id") == saleId } }
        AlertDialog.Builder(this).setTitle(if (paymentPending) "Venta registrada Â· pago pendiente" else "Venta registrada")
            .setMessage("NÃºmero: $saleId\nSubtotal: ${money(subtotal)} USD\nDescuento: ${money(discountAmount)} USD\nTOTAL: ${money(total)} USD\nPago: $paymentMethod\n${if (paymentPending) "ATENCIÃN: no se considera cobrada hasta que la administradora verifique el ingreso." else "Pago en efectivo registrado en caja."}\nVendedor: ${user.optString("displayName")}")
            .setNegativeButton("Cerrar") { _, _ -> showHome() }
            .setNeutralButton("Compartir recibo") { _, _ -> if (savedSale != null) shareSaleReceipt(savedSale) else showHome() }
            .setPositiveButton("Ver recibo") { _, _ -> if (savedSale != null) showSaleReceipt(savedSale) else showHome() }.show()
    }

    private fun saleReceiptText(sale: JSONObject): String {
        val items = sale.optJSONArray("items") ?: JSONArray()
        val lines = mutableListOf<String>()
        lines.add("LILI SHOP")
        lines.add("COMPROBANTE DE VENTA")
        lines.add("NÃºmero: ${sale.optString("id")}")
        lines.add("Fecha: ${formatDateTime(sale.optLong("timestamp"))}")
        lines.add("Vendedor: ${sale.optString("sellerName", sale.optString("sellerUsername"))}")
        lines.add("--------------------------------")
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            lines.add("${item.optString("name")} x${item.optInt("quantity")}")
            lines.add("  ${money(item.optDouble("unitPrice"))} USD c/u Â· ${money(item.optDouble("lineTotal"))} USD")
        }
        lines.add("--------------------------------")
        lines.add("Subtotal: ${money(sale.optDouble("subtotal", sale.optDouble("total")))} USD")
        lines.add("Descuento: ${money(sale.optDouble("discountAmount"))} USD")
        lines.add("TOTAL: ${money(sale.optDouble("total"))} USD")
        if (sale.optDouble("returnedTotal", 0.0) > 0.0) {
            lines.add("Reembolsado: ${money(sale.optDouble("returnedTotal"))} USD")
            lines.add("Neto despuÃ©s de devoluciones: ${money((sale.optDouble("total") - sale.optDouble("returnedTotal")).coerceAtLeast(0.0))} USD")
        }
        lines.add("Medio de pago: ${sale.optString("paymentMethod")}")
        lines.add("Estado del pago: ${paymentStatusLabel(sale)}")
        if (sale.optString("paymentReference").isNotBlank()) lines.add("Referencia: ${sale.optString("paymentReference")}")
        if (sale.optString("refundStatus") == "PENDING") lines.add("REEMBOLSO DE ANULACIÃN PENDIENTE DE CONFIRMACIÃN")
        val returnRecords = sale.optJSONArray("returns") ?: JSONArray()
        for (i in 0 until returnRecords.length()) {
            val record = returnRecords.optJSONObject(i) ?: continue
            if (record.optString("refundStatus") == "PENDING") lines.add("Reembolso pendiente de devoluciÃ³n ${record.optString("id")}: ${money(record.optDouble("refundAmount"))} USD")
        }
        lines.add("Estado de la venta: ${when (sale.optString("status")) { "RETURNED" -> "DEVUELTA"; "PARTIALLY_RETURNED" -> "DEVOLUCIÃN PARCIAL"; "VOIDED" -> "ANULADA"; "CANCELLED_PENDING_PAYMENT" -> "CANCELADA Â· PAGO NO CONFIRMADO"; else -> "COMPLETADA" }}")
        lines.add("Gracias por comprar en Lili Shop")
        return lines.joinToString("\n")
    }

    private fun shareSaleReceipt(sale: JSONObject) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Recibo Lili Shop ${sale.optString("id")}")
            putExtra(Intent.EXTRA_TEXT, saleReceiptText(sale))
        }
        try { startActivity(Intent.createChooser(send, "Compartir recibo")) }
        catch (_: Exception) { toast("No hay una aplicaciÃ³n disponible para compartir el recibo.") }
    }

    private fun showSaleReceipt(sale: JSONObject) {
        AlertDialog.Builder(this).setTitle("Recibo ${sale.optString("id")}")
            .setMessage(saleReceiptText(sale))
            .setNegativeButton("Cerrar", null)
            .setPositiveButton("Compartir") { _, _ -> shareSaleReceipt(sale) }.show()
    }

    private fun returnedAmountForProduct(sale: JSONObject, productId: String): Double {
        val returns = sale.optJSONArray("returns") ?: JSONArray()
        var amount = 0.0
        for (i in 0 until returns.length()) {
            val record = returns.optJSONObject(i) ?: continue
            val items = record.optJSONArray("items") ?: JSONArray()
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                if (item.optString("productId") == productId) amount += item.optDouble("refundAmount", 0.0).coerceAtLeast(0.0)
            }
        }
        return amount
    }

    private fun commissionSettlementAlreadyStarted(sale: JSONObject): Boolean {
        val timestamp = sale.optLong("timestamp", 0L)
        val settlements = readPayrollSettlements()
        val seller = sale.optString("sellerUsername")
        val adminPeriod = configuredPeriodAt("ADMIN", ADMIN, "COMMISSION", timestamp)
        if (settlementIndex(settlements, "ADMIN", ADMIN, "COMMISSION", adminPeriod) >= 0) return true
        val workerPeriod = configuredPeriodAt(seller, WORKER, "COMMISSION", timestamp)
        return settlementIndex(settlements, seller, WORKER, "COMMISSION", workerPeriod) >= 0
    }

    private fun returnedQuantity(sale: JSONObject, productId: String): Int {
        val returns = sale.optJSONArray("returns") ?: JSONArray()
        var total = 0
        for (i in 0 until returns.length()) {
            val record = returns.optJSONObject(i) ?: continue
            val items = record.optJSONArray("items") ?: JSONArray()
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                if (item.optString("productId") == productId) total += item.optInt("quantity", 0).coerceAtLeast(0)
            }
        }
        return total
    }

    // Ajusta automÃ¡ticamente las liquidaciones existentes sin reescribir pagos histÃ³ricos.
    // Si ya se pagÃ³ mÃ¡s de lo que queda devengado, conserva el pago y registra el saldo a compensar.
    private fun applyCommissionReturnAdjustment(sale: JSONObject, returnId: String, refund: Double, returnedCost: Double): Pair<JSONArray, Int> {
        val settlements = readPayrollSettlements()
        val timestamp = sale.optLong("timestamp", 0L)
        val seller = sale.optString("sellerUsername")
        val items = sale.optJSONArray("items") ?: JSONArray()
        var originalCost = 0.0
        for (i in 0 until items.length()) originalCost += items.optJSONObject(i)?.optDouble("lineCost", 0.0)?.coerceAtLeast(0.0) ?: 0.0
        val oldRevenue = (sale.optDouble("total", 0.0) - (sale.optDouble("returnedTotal", 0.0) - refund)).coerceAtLeast(0.0)
        val newRevenue = (sale.optDouble("total", 0.0) - sale.optDouble("returnedTotal", 0.0)).coerceAtLeast(0.0)
        val oldCost = (originalCost - (sale.optDouble("returnedCost", 0.0) - returnedCost)).coerceAtLeast(0.0)
        val newCost = (originalCost - sale.optDouble("returnedCost", 0.0)).coerceAtLeast(0.0)
        var changed = 0
        val targets = listOf(
            Triple("ADMIN", ADMIN, configuredPeriodAt("ADMIN", ADMIN, "COMMISSION", timestamp)),
            Triple(seller, WORKER, configuredPeriodAt(seller, WORKER, "COMMISSION", timestamp))
        )
        for ((username, role, period) in targets) {
            val index = settlementIndex(settlements, username, role, "COMMISSION", period)
            if (index < 0) continue
            val record = settlements.optJSONObject(index) ?: continue
            val adjustments = record.optJSONArray("commissionAdjustments") ?: JSONArray()
            if ((0 until adjustments.length()).any { adjustments.optJSONObject(it)?.optString("returnId") == returnId }) continue
            val rate = compensationConfigAt(username, role, timestamp).optDouble("commissionPercent", 0.0).coerceIn(0.0, 100.0) / 100.0
            val before = (oldRevenue - oldCost).coerceAtLeast(0.0) * rate
            val after = (newRevenue - newCost).coerceAtLeast(0.0) * rate
            val delta = before - after
            if (kotlin.math.abs(delta) < 0.005) continue
            val oldAccrued = record.optDouble("accruedAmount", 0.0).coerceAtLeast(0.0)
            val newAccrued = (oldAccrued - delta).coerceAtLeast(0.0)
            val paid = record.optDouble("paidAmount", 0.0).coerceAtLeast(0.0)
            val overpaid = (paid - newAccrued).coerceAtLeast(0.0)
            record.put("accruedAmount", newAccrued)
            record.put("overpaidAmount", overpaid)
            record.put("status", when {
                overpaid > 0.005 -> "OVERPAID"
                paid + 0.005 >= newAccrued -> "PAID"
                paid > 0.005 -> "PARTIAL"
                else -> "OPEN"
            })
            adjustments.put(JSONObject().apply {
                put("id", "CA-$returnId-${role}"); put("returnId", returnId); put("saleId", sale.optString("id"))
                put("timestamp", System.currentTimeMillis()); put("amount", delta)
                put("previousAccrued", oldAccrued); put("newAccrued", newAccrued)
                put("paidAmountUnchanged", paid); put("overpaidAmount", overpaid)
                put("username", username); put("role", role); put("periodStart", period.start); put("periodEnd", period.end)
            })
            record.put("commissionAdjustments", adjustments)
            changed++
        }
        return settlements to changed
    }

    private fun showSaleReturnDialog(sale: JSONObject) {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("Las devoluciones requieren autorizaciÃ³n de la administradora o delegaciÃ³n vigente."); return }
        if (sale.optString("status") == "VOIDED" || sale.optString("status") == "RETURNED" || sale.optString("status") == "CANCELLED_PENDING_PAYMENT") {
            toast("Esta venta ya estÃ¡ anulada, cancelada o devuelta por completo."); return
        }
        if (!isPaymentConfirmed(sale)) {
            toast("No se puede tramitar una devoluciÃ³n de una venta cuyo pago aÃºn no estÃ¡ confirmado."); return
        }
        if (sale.optString("deviceId") != getOrCreateDeviceId()) {
            toast("Esta venta pertenece a otro telÃ©fono. Primero debe conciliarse la sincronizaciÃ³n de inventario y caja; no se modificÃ³ nada."); return
        }
        val items = sale.optJSONArray("items") ?: JSONArray()
        val inputs = mutableListOf<Pair<JSONObject, EditText>>()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 8, 28, 0) }
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val productId = item.optString("productId")
            val remaining = (item.optInt("quantity", 0) - returnedQuantity(sale, productId)).coerceAtLeast(0)
            if (remaining <= 0) continue
            box.addView(label("${item.optString("name")} Â· quedan $remaining por devolver"))
            val input = field("Cantidad a devolver (0â$remaining)", decimal = false)
            input.inputType = InputType.TYPE_CLASS_NUMBER
            box.addView(input)
            inputs.add(item to input)
        }
        if (inputs.isEmpty()) { toast("No quedan unidades disponibles para devolver."); return }
        val reason = field("Motivo obligatorio de la devoluciÃ³n")
        box.addView(label("Motivo")); box.addView(reason)
        AlertDialog.Builder(this).setTitle("Registrar devoluciÃ³n")
            .setMessage("Venta ${sale.optString("id")} Â· Total original ${money(sale.optDouble("total"))} USD. Se conservarÃ¡ la venta original y se registrarÃ¡ una operaciÃ³n separada.")
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Continuar", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val why = reason.text.toString().trim()
                        if (why.isBlank()) { toast("Escribe el motivo de la devoluciÃ³n."); return@setOnClickListener }
                        val selected = mutableListOf<JSONObject>()
                        var refund = 0.0; var returnedCost = 0.0
                        for ((item, input) in inputs) {
                            val qty = input.text.toString().trim().toIntOrNull() ?: 0
                            val remaining = (item.optInt("quantity", 0) - returnedQuantity(sale, item.optString("productId"))).coerceAtLeast(0)
                            if (qty < 0 || qty > remaining) { toast("Revisa las cantidades: no puedes devolver mÃ¡s unidades de las vendidas."); return@setOnClickListener }
                            if (qty == 0) continue
                            val originalQty = item.optInt("quantity", 0).coerceAtLeast(1)
                            val unitRefund = item.optDouble("lineTotal", 0.0) / originalQty
                            val unitCost = item.optDouble("lineCost", 0.0) / originalQty
                            val rowRefund = unitRefund * qty
                            val rowCost = unitCost * qty
                            refund += rowRefund; returnedCost += rowCost
                            selected.add(JSONObject().apply { put("productId", item.optString("productId")); put("name", item.optString("name")); put("quantity", qty); put("refundAmount", rowRefund); put("returnedCost", rowCost) })
                        }
                        if (selected.isEmpty() || refund <= 0.0) { toast("Indica al menos una cantidad vÃ¡lida para devolver."); return@setOnClickListener }
                        val isCash = sale.optString("paymentMethod") == "Efectivo"
                        val openSession = if (isCash) currentOpenCashSession(readCashSessions()) else null
                        if (isCash && openSession == null) { toast("Abre la caja antes de devolver efectivo. No se modificÃ³ la venta ni el inventario."); return@setOnClickListener }
                        AlertDialog.Builder(this).setTitle("Confirmar devoluciÃ³n")
                            .setMessage("Importe a reembolsar: ${money(refund)} USD\nUnidades: ${selected.sumOf { it.optInt("quantity") }}\nMotivo: $why\n\nÂ¿Confirmas que el reembolso se entregarÃ¡ al cliente?")
                            .setNegativeButton("No") { _, _ -> }
                            .setPositiveButton("SÃ­, registrar") { _, _ ->
                                val freshSales = readSales()
                                val saleIndex = (0 until freshSales.length()).firstOrNull { freshSales.optJSONObject(it)?.optString("id") == sale.optString("id") } ?: -1
                                val freshSale = if (saleIndex >= 0) freshSales.optJSONObject(saleIndex) else null
                                if (freshSale == null || !isPaymentConfirmed(freshSale) || freshSale.optString("status") in setOf("RETURNED", "VOIDED", "CANCELLED_PENDING_PAYMENT")) { toast("La venta cambiÃ³ o su pago ya no estÃ¡ confirmado. Actualiza el historial."); showSalesHistory(); return@setPositiveButton }
                                // Revalidar cantidades inmediatamente antes de tocar existencias.
                                for (row in selected) {
                                    val id = row.optString("productId")
                                    val original = (0 until (freshSale.optJSONArray("items")?.length() ?: 0)).mapNotNull { freshSale.optJSONArray("items")?.optJSONObject(it) }.firstOrNull { it.optString("productId") == id }
                                    val availableToReturn = (original?.optInt("quantity", 0) ?: 0) - returnedQuantity(freshSale, id)
                                    if (row.optInt("quantity") > availableToReturn) { toast("La cantidad disponible cambiÃ³. No se registrÃ³ la devoluciÃ³n."); showSalesHistory(); return@setPositiveButton }
                                }
                                val products = readProducts()
                                for (row in selected) {
                                    val id = row.optString("productId"); val ix = findProductIndex(products, id)
                                    if (ix < 0) { toast("No se encontrÃ³ un producto de esta venta. No se registrÃ³ la devoluciÃ³n."); return@setPositiveButton }
                                }
                                val now = System.currentTimeMillis(); val returnId = "DV-$now-${(0..999).random()}"
                                for (row in selected) {
                                    val ix = findProductIndex(products, row.optString("productId")); val product = products.optJSONObject(ix) ?: continue
                                    product.put("stock", product.optInt("stock", 0) + row.optInt("quantity"))
                                    val movements = product.optJSONArray("stockMovements") ?: JSONArray()
                                    movements.put(JSONObject().apply { put("type", "RETURN"); put("saleId", sale.optString("id")); put("returnId", returnId); put("quantity", row.optInt("quantity")); put("timestamp", now); put("username", user.optString("username")) })
                                    product.put("stockMovements", movements); product.put("updatedAt", now)
                                }
                                val returnItems = JSONArray(); selected.forEach { returnItems.put(it) }
                                val returns = freshSale.optJSONArray("returns") ?: JSONArray()
                                val cashRefund = sale.optString("paymentMethod") == "Efectivo"
                returns.put(JSONObject().apply {
                    put("id", returnId); put("timestamp", now); put("username", user.optString("username"))
                    put("reason", why); put("refundAmount", refund); put("returnedCost", returnedCost)
                    put("items", returnItems); put("refundMethod", sale.optString("paymentMethod"))
                    put("refundStatus", if (cashRefund) "CONFIRMED" else "PENDING")
                })
                                freshSale.put("returns", returns)
                                val totalReturned = (freshSale.optDouble("returnedTotal", 0.0) + refund).coerceAtMost(freshSale.optDouble("total", 0.0))
                                freshSale.put("returnedTotal", totalReturned); freshSale.put("returnedCost", freshSale.optDouble("returnedCost", 0.0) + returnedCost)
                                val originalItems = freshSale.optJSONArray("items") ?: JSONArray()
                                var allUnitsReturned = true
                                for (k in 0 until originalItems.length()) {
                                    val originalItem = originalItems.optJSONObject(k) ?: continue
                                    if (returnedQuantity(freshSale, originalItem.optString("productId")) < originalItem.optInt("quantity", 0)) allUnitsReturned = false
                                }
                                freshSale.put("status", if (allUnitsReturned) "RETURNED" else "PARTIALLY_RETURNED")
                                freshSale.put("lastReturnAt", now)
                                val (updatedSettlements, adjustedSettlementCount) = applyCommissionReturnAdjustment(freshSale, returnId, refund, returnedCost)
                                val settlementStarted = commissionSettlementAlreadyStarted(freshSale)
                                freshSale.put("commissionAdjustmentRequired", settlementStarted && adjustedSettlementCount == 0)
                                val editor = prefs.edit().putString(PRODUCTS_KEY, products.toString()).putString(SALES_KEY, freshSales.toString())
                                if (adjustedSettlementCount > 0) editor.putString(PAYROLL_SETTLEMENTS_KEY, updatedSettlements.toString())
                                if (isCash && openSession != null) {
                                    val movements = readCashMovements()
                                    movements.put(JSONObject().apply { put("id", "CM-$returnId"); put("sessionId", openSession.optString("id")); put("type", "REFUND"); put("amount", refund); put("note", "DevoluciÃ³n $returnId de venta ${sale.optString("id")}"); put("saleId", sale.optString("id")); put("returnId", returnId); put("timestamp", now); put("username", user.optString("username")) })
                                    editor.putString(CASH_MOVEMENTS_KEY, movements.toString())
                                }
                                if (!editor.commit()) { toast("No se pudo guardar la devoluciÃ³n. Revisa el estado antes de repetir."); return@setPositiveButton }
                                logEvent(user.optString("username"), "RegistrÃ³ devoluciÃ³n $returnId de venta ${sale.optString("id")} por ${money(refund)} USD. Motivo: $why")
                                dialog.dismiss()
                                if (adjustedSettlementCount > 0) toast("DevoluciÃ³n registrada. Se ajustaron $adjustedSettlementCount liquidaciones de comisiÃ³n; si hubo pagos superiores al nuevo devengado, quedaron registrados como saldo a compensar.")
                                else if (settlementStarted) toast("DevoluciÃ³n registrada, pero no se pudo localizar una liquidaciÃ³n ajustable. Revisa el historial de remuneraciÃ³n.")
                                else toast("DevoluciÃ³n registrada y existencias actualizadas.")
                                showSalesHistory()
                            }.show()
                    }
                }
                dialog.show()
            }
    }

    // --------------------------------------------------
    // DESCUENTOS Y PROMOCIONES
    // --------------------------------------------------

    private fun readDiscountRules(): JSONArray = try {
        JSONArray(prefs.getString(DISCOUNT_RULES_KEY, "[]"))
    } catch (_: Exception) { JSONArray() }

    private fun saveDiscountRules(rules: JSONArray): Boolean =
        prefs.edit().putString(DISCOUNT_RULES_KEY, rules.toString()).commit()

    private fun parseDiscountDate(value: String): Long? {
        if (value.isBlank()) return null
        return try {
            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).apply { isLenient = false }
                .parse(value.trim())?.time
        } catch (_: Exception) { null }
    }

    private fun discountValueLabel(rule: JSONObject): String {
        val value = rule.optDouble("value", 0.0)
        return if (rule.optString("valueType") == "PERCENT") "${money(value)}%" else "${money(value)} USD"
    }

    private fun isDiscountAuthorized(rule: JSONObject, user: JSONObject): Boolean {
        if (!hasPermission(user, DISCOUNTS) && !isStoreManager(user)) return false
        val allowed = rule.optJSONArray("authorizedUsers") ?: JSONArray()
        if (allowed.length() == 0) return true
        val username = user.optString("username")
        for (i in 0 until allowed.length()) if (allowed.optString(i).equals(username, true)) return true
        return false
    }

    private fun eligibleDiscountRules(user: JSONObject, cart: Map<String, Int>, products: JSONArray): JSONArray {
        val result = JSONArray()
        val rules = readDiscountRules()
        val now = System.currentTimeMillis()
        var subtotal = 0.0
        var quantity = 0
        for ((id, qty) in cart) {
            val ix = findProductIndex(products, id)
            val product = if (ix >= 0) products.optJSONObject(ix) else null
            if (product != null) { subtotal += product.optDouble("price", 0.0) * qty; quantity += qty }
        }
        for (i in 0 until rules.length()) {
            val rule = rules.optJSONObject(i) ?: continue
            if (!rule.optBoolean("enabled", true) || !isDiscountAuthorized(rule, user)) continue
            val from = rule.optLong("activeFrom", 0L)
            val until = rule.optLong("activeUntil", 0L)
            if (from > 0L && now < from) continue
            if (until > 0L && now > until) continue
            if (subtotal < rule.optDouble("minPurchase", 0.0)) continue
            if (quantity < rule.optInt("minQuantity", 0)) continue
            if (rule.optString("type") == "ITEM") {
                val productId = rule.optString("productId")
                val category = rule.optString("category")
                val hasMatch = cart.keys.any { id ->
                    val ix = findProductIndex(products, id)
                    val product = if (ix >= 0) products.optJSONObject(ix) else null
                    product != null && (productId.isBlank() && category.isBlank() ||
                        productId.isNotBlank() && id == productId ||
                        category.isNotBlank() && product.optString("category").equals(category, true))
                }
                if (!hasMatch) continue
            }
            result.put(rule)
        }
        return result
    }

    private fun calculateDiscount(lines: List<Map.Entry<String, Int>>, products: JSONArray, rule: JSONObject?): JSONObject {
        var subtotal = 0.0
        val itemDiscounts = JSONObject()
        for ((id, quantity) in lines) {
            val ix = findProductIndex(products, id)
            val product = if (ix >= 0) products.optJSONObject(ix) else null
            if (product != null) subtotal += product.optDouble("price", 0.0) * quantity
        }
        if (rule == null || !rule.optBoolean("enabled", true)) {
            return JSONObject().put("subtotal", subtotal).put("discountAmount", 0.0).put("total", subtotal).put("itemDiscounts", itemDiscounts)
        }
        val value = rule.optDouble("value", 0.0).coerceAtLeast(0.0)
        var discount = 0.0
        if (rule.optString("type") == "ITEM") {
            val productId = rule.optString("productId")
            val category = rule.optString("category")
            for ((id, quantity) in lines) {
                val ix = findProductIndex(products, id)
                val product = if (ix >= 0) products.optJSONObject(ix) else null
                if (product == null) continue
                val matches = (productId.isBlank() && category.isBlank()) ||
                    (productId.isNotBlank() && id == productId) ||
                    (category.isNotBlank() && product.optString("category").equals(category, true))
                if (!matches) continue
                val lineSubtotal = product.optDouble("price", 0.0) * quantity
                val lineDiscount = if (rule.optString("valueType") == "PERCENT") lineSubtotal * value / 100.0 else value * quantity
                val capped = lineDiscount.coerceIn(0.0, lineSubtotal)
                itemDiscounts.put(id, capped)
                discount += capped
            }
        } else {
            discount = if (rule.optString("valueType") == "PERCENT") subtotal * value / 100.0 else value
            discount = discount.coerceIn(0.0, subtotal)
            // Distribuye el descuento de compra entre las lÃ­neas para que la suma
            // de los importes por artÃ­culo coincida con el total de la venta.
            var allocated = 0.0
            val nonEmptyLines = lines.filter { it.value > 0 }
            for ((position, entry) in nonEmptyLines.withIndex()) {
                val id = entry.key
                val ix = findProductIndex(products, id)
                val product = if (ix >= 0) products.optJSONObject(ix) else null
                val lineSubtotal = (product?.optDouble("price", 0.0) ?: 0.0) * entry.value
                val share = if (position == nonEmptyLines.lastIndex) discount - allocated
                    else if (subtotal > 0.0) discount * lineSubtotal / subtotal else 0.0
                val safeShare = share.coerceAtLeast(0.0)
                itemDiscounts.put(id, safeShare)
                allocated += safeShare
            }
        }
        return JSONObject().put("subtotal", subtotal).put("discountAmount", discount)
            .put("total", (subtotal - discount).coerceAtLeast(0.0)).put("itemDiscounts", itemDiscounts)
    }

    private fun showDiscountManagement() {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("Solo la administraciÃ³n puede crear o modificar promociones."); showHome(); return }
        baseScreen("Descuentos y promociones", "La administraciÃ³n define las reglas; los trabajadores solo aplican las autorizadas.")
        content.addView(button("Crear descuento o promociÃ³n") { showDiscountForm(null) })
        content.addView(button("Consultar productos de baja rotaciÃ³n") { showSlowMovingProducts() })
        content.addView(section("Reglas registradas"))
        val rules = readDiscountRules()
        if (rules.length() == 0) content.addView(note("TodavÃ­a no hay descuentos ni promociones."))
        for (i in rules.length() - 1 downTo 0) {
            val rule = rules.optJSONObject(i) ?: continue
            val status = if (rule.optBoolean("enabled", true)) "ACTIVA (segÃºn vigencia)" else "DESACTIVADA"
            val typeLabel = if (rule.optString("type") == "ITEM") "Por producto" else "Por compra"
            val target = when {
                rule.optString("productId").isNotBlank() -> "Producto: ${rule.optString("productName", rule.optString("productId"))}"
                rule.optString("category").isNotBlank() -> "CategorÃ­a: ${rule.optString("category")}"
                else -> "Todos los productos elegibles"
            }
            content.addView(note("${rule.optString("name")} Â· $status\n$typeLabel Â· ${discountValueLabel(rule)}\n$target\nCompra mÃ­nima: ${money(rule.optDouble("minPurchase"))} USD Â· Cantidad mÃ­nima: ${rule.optInt("minQuantity")}\nDesde: ${if (rule.optLong("activeFrom") > 0) formatDateTime(rule.optLong("activeFrom")) else "Sin lÃ­mite"}\nHasta: ${if (rule.optLong("activeUntil") > 0) formatDateTime(rule.optLong("activeUntil")) else "Sin lÃ­mite"}"))
            content.addView(button("Editar: ${rule.optString("name")}") { showDiscountForm(rule) })
            content.addView(button(if (rule.optBoolean("enabled", true)) "Desactivar" else "Activar") {
                val fresh = readDiscountRules()
                val index = (0 until fresh.length()).firstOrNull { fresh.optJSONObject(it)?.optString("id") == rule.optString("id") }
                if (index == null) { toast("La regla ya no existe."); showDiscountManagement(); return@button }
                val updated = fresh.optJSONObject(index) ?: return@button
                updated.put("enabled", !updated.optBoolean("enabled", true))
                if (saveDiscountRules(fresh)) {
                    logEvent(user.optString("username"), "${if (updated.optBoolean("enabled")) "ActivÃ³" else "DesactivÃ³"} promociÃ³n ${updated.optString("name")}")
                    showDiscountManagement()
                } else toast("No se pudo guardar el cambio.")
            })
        }
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showSlowMovingProducts() {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("Este informe estÃ¡ reservado a la administraciÃ³n."); return }
        baseScreen("Productos de baja rotaciÃ³n", "Productos con existencias y sin ventas registradas en los Ãºltimos 30 dÃ­as")
        val products = readProducts()
        val sales = readSales()
        val cutoff = System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1000L
        val soldRecently = mutableSetOf<String>()
        for (i in 0 until sales.length()) {
            val sale = sales.optJSONObject(i) ?: continue
            if (sale.optLong("timestamp", 0L) < cutoff || sale.optString("status") !in setOf("COMPLETED", "PARTIALLY_RETURNED") || !isPaymentConfirmed(sale)) continue
            val items = sale.optJSONArray("items") ?: JSONArray()
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                if (item.optInt("quantity", 0) > returnedQuantity(sale, item.optString("productId"))) soldRecently.add(item.optString("productId"))
            }
        }
        var count = 0
        for (i in 0 until products.length()) {
            val product = products.optJSONObject(i) ?: continue
            val id = product.optString("id")
            if (product.optInt("stock", 0) <= 0 || id in soldRecently) continue
            count++
            content.addView(note("${product.optString("name")} Â· ${product.optString("category")}\nCÃ³digo: ${product.optString("code")} Â· Existencia: ${product.optInt("stock")}\nPrecio actual: ${money(product.optDouble("price"))} USD"))
            content.addView(button("Crear descuento para ${product.optString("name")}") {
                val seed = JSONObject().apply {
                    put("type", "ITEM"); put("productId", id); put("productName", product.optString("name"))
                    put("category", ""); put("valueType", "PERCENT"); put("enabled", true)
                    put("minPurchase", 0.0); put("minQuantity", 0)
                }
                showDiscountForm(null, id)
            })
        }
        if (count == 0) content.addView(note("No se encontraron productos con existencias sin ventas durante los Ãºltimos 30 dÃ­as."))
        content.addView(button("Volver a descuentos") { showDiscountManagement() })
    }

    private fun showDiscountForm(existing: JSONObject?, presetProductId: String = "") {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("No tienes autorizaciÃ³n para modificar promociones."); return }
        val name = field("Nombre o concepto de la promociÃ³n")
        name.setText(existing?.optString("name").orEmpty())
        val type = spinner(listOf("Por compra completa", "Por producto o categorÃ­a"))
        type.setSelection(if (existing?.optString("type") == "ITEM" || presetProductId.isNotBlank()) 1 else 0)
        val valueType = spinner(listOf("Porcentaje (%)", "Importe fijo (USD)"))
        valueType.setSelection(if (existing?.optString("valueType") == "AMOUNT") 1 else 0)
        val value = field("Valor del descuento", decimal = true)
        value.setText(if (existing != null) existing.optString("value") else "")
        val categoryOptions = listOf("Todas las categorÃ­as") + (categories + readCustomCategories()).distinct()
        val category = spinner(categoryOptions)
        val oldCategory = existing?.optString("category").orEmpty()
        category.setSelection(categoryOptions.indexOf(oldCategory).coerceAtLeast(0))
        val product = spinner(listOf("Todos los productos") + (0 until readProducts().length()).mapNotNull { readProducts().optJSONObject(it)?.let { p -> "${p.optString("name")} [${p.optString("id")}]" } })
        val productIds = mutableListOf("")
        val productArray = readProducts()
        for (i in 0 until productArray.length()) productIds.add(productArray.optJSONObject(i)?.optString("id").orEmpty())
        val oldProductIndex = productIds.indexOf(existing?.optString("productId")?.takeIf { it.isNotBlank() } ?: presetProductId).coerceAtLeast(0)
        product.setSelection(oldProductIndex)
        val minPurchase = field("Compra mÃ­nima en USD (0 = sin mÃ­nimo)", decimal = true)
        minPurchase.setText(existing?.optString("minPurchase", "0") ?: "0")
        val minQuantity = field("Cantidad mÃ­nima (0 = sin mÃ­nimo)", decimal = true)
        minQuantity.setText(existing?.optString("minQuantity", "0") ?: "0")
        val starts = field("Inicio dd/MM/aaaa HH:mm (vacÃ­o = inmediato)")
        val ends = field("Fin dd/MM/aaaa HH:mm (vacÃ­o = sin vencimiento)")
        starts.setText(existing?.optLong("activeFrom")?.takeIf { it > 0 }?.let { formatDateTime(it) }.orEmpty())
        ends.setText(existing?.optLong("activeUntil")?.takeIf { it > 0 }?.let { formatDateTime(it) }.orEmpty())
        val users = field("Usuarios autorizados separados por coma (vacÃ­o = todos con permiso)")
        val allowed = existing?.optJSONArray("authorizedUsers") ?: JSONArray()
        val allowedNames = (0 until allowed.length()).map { allowed.optString(it) }
        users.setText(allowedNames.joinToString(","))
        val enabled = CheckBox(this).apply { text = "PromociÃ³n habilitada"; isChecked = existing?.optBoolean("enabled", true) ?: true }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0)
            addView(label("Nombre / concepto")); addView(name)
            addView(label("Tipo")); addView(type)
            addView(label("Modalidad")); addView(valueType)
            addView(label("Valor")); addView(value)
            addView(label("CategorÃ­a aplicable")); addView(category)
            addView(label("Producto especÃ­fico (si se elige, prevalece sobre categorÃ­a)")); addView(product)
            addView(label("Condiciones")); addView(minPurchase); addView(minQuantity)
            addView(label("Vigencia")); addView(starts); addView(ends)
            addView(label("QuiÃ©n puede aplicarla")); addView(users); addView(enabled)
        }
        AlertDialog.Builder(this).setTitle(if (existing == null) "Nueva promociÃ³n" else "Editar promociÃ³n")
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Cancelar", null).setPositiveButton("Guardar", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val title = name.text.toString().trim()
                        val amount = numberOrNull(value.text.toString())
                        val minSpend = numberOrNull(minPurchase.text.toString())
                        val minQtyValue = numberOrNull(minQuantity.text.toString())
                        val startText = starts.text.toString().trim()
                        val endText = ends.text.toString().trim()
                        val startMillis = if (startText.isBlank()) 0L else parseDiscountDate(startText)
                        val endMillis = if (endText.isBlank()) 0L else parseDiscountDate(endText)
                        if (title.isBlank() || amount == null || !amount.isFinite() || amount <= 0.0 ||
                            (valueType.selectedItemPosition == 0 && amount > 100.0) ||
                            minSpend == null || !minSpend.isFinite() || minSpend < 0.0 ||
                            minQtyValue == null || !minQtyValue.isFinite() || minQtyValue < 0.0 || minQtyValue % 1.0 != 0.0 ||
                            (startText.isNotBlank() && startMillis == null) || (endText.isNotBlank() && endMillis == null) ||
                            (startMillis ?: 0L) > 0L && (endMillis ?: 0L) > 0L && startMillis!! > endMillis!!) {
                            toast("Revisa los datos: valor, mÃ­nimos y fechas deben ser vÃ¡lidos. El porcentaje no puede superar 100%.")
                            return@setOnClickListener
                        }
                        val selectedProductId = productIds.getOrNull(product.selectedItemPosition).orEmpty()
                        val selectedCategory = if (category.selectedItemPosition == 0 || selectedProductId.isNotBlank()) "" else category.selectedItem.toString()
                        val allowedUsers = JSONArray()
                        users.text.toString().split(",").map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase(Locale.ROOT) }.forEach { allowedUsers.put(it) }
                        val now = System.currentTimeMillis()
                        val rule = JSONObject().apply {
                            put("id", existing?.optString("id")?.takeIf { it.isNotBlank() } ?: "DS-$now-${(0..999).random()}")
                            put("name", title); put("type", if (type.selectedItemPosition == 1) "ITEM" else "PURCHASE")
                            put("valueType", if (valueType.selectedItemPosition == 0) "PERCENT" else "AMOUNT")
                            put("value", amount); put("category", selectedCategory); put("productId", selectedProductId)
                            if (selectedProductId.isNotBlank()) {
                                val ix = findProductIndex(productArray, selectedProductId)
                                put("productName", productArray.optJSONObject(ix)?.optString("name").orEmpty())
                            }
                            put("minPurchase", minSpend); put("minQuantity", minQtyValue.toInt())
                            put("activeFrom", startMillis ?: 0L); put("activeUntil", endMillis ?: 0L)
                            put("authorizedUsers", allowedUsers); put("enabled", enabled.isChecked)
                            put("updatedAt", now); put("updatedBy", user.optString("username"))
                            if (existing == null) { put("createdAt", now); put("createdBy", user.optString("username")) }
                        }
                        val fresh = readDiscountRules()
                        val index = (0 until fresh.length()).firstOrNull { fresh.optJSONObject(it)?.optString("id") == rule.optString("id") }
                        if (index == null) fresh.put(rule) else fresh.put(index, rule)
                        if (!saveDiscountRules(fresh)) { toast("No se pudo guardar la promociÃ³n."); return@setOnClickListener }
                        logEvent(user.optString("username"), "${if (existing == null) "CreÃ³" else "ModificÃ³"} promociÃ³n ${rule.optString("name")}")
                        dialog.dismiss(); showDiscountManagement()
                    }
                }
            }
    }

    private fun showPendingCashReconciliation() {
        val manager = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(manager)) {
            toast("No tienes permiso para revisar cobros recibidos.")
            showHome()
            return
        }
        baseScreen("Cobros recibidos pendientes", "RevisiÃ³n separada de las cajas locales")
        val pending = JSONArray(prefs.getString(TRANSFER_PENDING_CASH_KEY, "[]") ?: "[]")
        var visible = 0
        for (i in 0 until pending.length()) {
            val movement = pending.optJSONObject(i) ?: continue
            if (movement.optString("reconciliationStatus") != "PENDING") continue
            visible++
            content.addView(note(
                "Importe: ${money(movement.optDouble("amount", 0.0))} USD\n" +
                "Venta: ${movement.optString("saleId")}\n" +
                "TelÃ©fono: ${movement.optString("sourceDeviceId")}\n" +
                "Trabajador: ${movement.optString("sourceUsername")}\n" +
                "Caja de origen: ${movement.optString("sessionId", "No indicada")}\n" +
                "Fecha original: ${formatDateTime(movement.optLong("timestamp", 0L))}\n" +
                "Recibido: ${formatDateTime(movement.optLong("receivedAt", 0L))}\n" +
                "Nota: ${movement.optString("note")}"
            ))
            val movementId = movement.optString("id")
            content.addView(button("Marcar como revisado (sin registrar en caja)") {
                val latest = JSONArray(prefs.getString(TRANSFER_PENDING_CASH_KEY, "[]") ?: "[]")
                var changed = false
                for (j in 0 until latest.length()) {
                    val item = latest.optJSONObject(j) ?: continue
                    if (item.optString("id") == movementId && item.optString("reconciliationStatus") == "PENDING") {
                        item.put("reconciliationStatus", "REVIEWED")
                        item.put("reviewedAt", System.currentTimeMillis())
                        item.put("reviewedBy", currentUser?.optString("username").orEmpty())
                        changed = true
                        break
                    }
                }
                if (!changed || !prefs.edit().putString(TRANSFER_PENDING_CASH_KEY, latest.toString()).commit()) {
                    toast("No se pudo actualizar el estado del movimiento.")
                } else {
                    logEvent(currentUser?.optString("username") ?: "", "MarcÃ³ como revisado el cobro recibido $movementId sin incorporarlo a caja")
                    showPendingCashReconciliation()
                }
            })
        }
        if (visible == 0) content.addView(note("No hay cobros pendientes de revisiÃ³n."))
        content.addView(button("Volver a caja") { showCashManagement() })
    }

    // Lectura y cÃ¡lculo de caja. Cada funciÃ³n devuelve tipos concretos para evitar
    // inferencias ambiguas del compilador Kotlin.
    private fun readCashSessions(): JSONArray = try {
        JSONArray(prefs.getString(CASH_SESSIONS_KEY, "[]"))
    } catch (_: Exception) { JSONArray() }

    private fun readCashMovements(): JSONArray = try {
        JSONArray(prefs.getString(CASH_MOVEMENTS_KEY, "[]"))
    } catch (_: Exception) { JSONArray() }

    private fun currentOpenCashSession(sessions: JSONArray): JSONObject? {
        for (i in sessions.length() - 1 downTo 0) {
            val session = sessions.optJSONObject(i) ?: continue
            if (session.optString("status") == "OPEN") return session
        }
        return null
    }

    private fun cashSessionTotals(sessionId: String, movements: JSONArray): Triple<Double, Double, Double> {
        var incoming = 0.0
        var outgoing = 0.0
        var sales = 0.0
        for (i in 0 until movements.length()) {
            val movement = movements.optJSONObject(i) ?: continue
            if (movement.optString("sessionId") != sessionId) continue
            val amount = movement.optDouble("amount", 0.0)
            when (movement.optString("type")) {
                "IN" -> incoming += amount
                "OUT" -> outgoing += amount
                "SALE" -> sales += amount
                "REFUND" -> outgoing += amount
            }
        }
        return Triple(incoming, outgoing, sales)
    }

    private fun expectedCash(session: JSONObject, movements: JSONArray): Double {
        val (incoming, outgoing, sales) = cashSessionTotals(session.optString("id"), movements)
        return session.optDouble("openingAmount", 0.0) + incoming + sales - outgoing
    }

    private fun showCashManagement() {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) {
            toast("La caja estÃ¡ reservada a la administradora o a una delegaciÃ³n vigente.")
            showHome()
            return
        }
        baseScreen("Caja y cierre de caja", "Control de efectivo Â· Solo administraciÃ³n")
        val pendingImportedCash = JSONArray(prefs.getString(TRANSFER_PENDING_CASH_KEY, "[]") ?: "[]")
        var pendingCount = 0
        for (i in 0 until pendingImportedCash.length()) {
            if (pendingImportedCash.optJSONObject(i)?.optString("reconciliationStatus") == "PENDING") pendingCount++
        }
        content.addView(note("Cobros recibidos de telÃ©fonos trabajadores pendientes de revisiÃ³n: $pendingCount. Estos importes no se suman automÃ¡ticamente a la caja local."))
        content.addView(button("Revisar cobros recibidos ($pendingCount)") { showPendingCashReconciliation() })
        val sessions = readCashSessions()
        val movements = readCashMovements()
        val active = currentOpenCashSession(sessions)
        if (active == null) {
            content.addView(note("No hay una caja abierta. Para registrar ventas en efectivo primero debes abrir la caja."))
            content.addView(section("Abrir caja"))
            val opening = field("Efectivo inicial en USD", decimal = true)
            content.addView(label("Importe inicial")); content.addView(opening)
            content.addView(button("Abrir caja") {
                val amount = numberOrNull(opening.text.toString())
                if (amount == null || !amount.isFinite() || amount < 0.0) {
                    toast("Escribe un importe inicial vÃ¡lido, igual o mayor que cero.")
                    return@button
                }
                val latest = readCashSessions()
                if (currentOpenCashSession(latest) != null) {
                    toast("Ya existe una caja abierta."); showCashManagement(); return@button
                }
                val now = System.currentTimeMillis()
                val id = "CJ-$now-${(0..999).random()}"
                val session = JSONObject().apply {
                    put("id", id); put("openedAt", now); put("openedBy", user.optString("username"))
                    put("openingAmount", amount); put("status", "OPEN")
                }
                latest.put(session)
                val latestMovements = readCashMovements()
                latestMovements.put(JSONObject().apply {
                    put("id", "CM-$now-OPEN"); put("sessionId", id); put("type", "OPENING")
                    put("amount", amount); put("note", "Fondo inicial"); put("timestamp", now)
                    put("username", user.optString("username"))
                })
                val saved = prefs.edit()
                    .putString(CASH_SESSIONS_KEY, latest.toString())
                    .putString(CASH_MOVEMENTS_KEY, latestMovements.toString())
                    .commit()
                if (!saved) { toast("No se pudo guardar la apertura de caja."); return@button }
                logEvent(user.optString("username"), "AbriÃ³ caja $id con fondo inicial ${money(amount)} USD")
                toast("Caja abierta correctamente.")
                showCashManagement()
            })
        } else {
            val id = active.optString("id")
            val (incoming, outgoing, sales) = cashSessionTotals(id, movements)
            val expected = active.optDouble("openingAmount", 0.0) + incoming + sales - outgoing
            content.addView(note(
                "ESTADO: CAJA ABIERTA\nNÃºmero: $id\nApertura: ${formatDateTime(active.optLong("openedAt"))}\nResponsable: ${active.optString("openedBy")}\nFondo inicial: ${money(active.optDouble("openingAmount"))} USD\nEntradas manuales: ${money(incoming)} USD\nVentas en efectivo: ${money(sales)} USD\nSalidas: ${money(outgoing)} USD\nEFECTIVO ESPERADO: ${money(expected)} USD"
            ))
            content.addView(section("Movimientos de la sesiÃ³n"))
            var movementCount = 0
            for (i in movements.length() - 1 downTo 0) {
                val movement = movements.optJSONObject(i) ?: continue
                if (movement.optString("sessionId") != id || movement.optString("type") == "OPENING") continue
                movementCount++
                val movementName = when (movement.optString("type")) {
                    "IN" -> "ENTRADA"
                    "OUT" -> "SALIDA"
                    "SALE" -> "VENTA EN EFECTIVO"
                    "REFUND" -> "DEVOLUCIÃN DE EFECTIVO"
                    else -> movement.optString("type")
                }
                val sign = if (movement.optString("type") == "OUT") "â" else "+"
                content.addView(note("$movementName Â· ${formatDateTime(movement.optLong("timestamp"))}\n$sign${money(movement.optDouble("amount"))} USD Â· ${movement.optString("note")}\nRegistrÃ³: ${movement.optString("username")}"))
            }
            if (movementCount == 0) content.addView(note("No hay movimientos adicionales en esta sesiÃ³n."))
            content.addView(section("Registrar movimiento"))
            content.addView(button("Registrar entrada de efectivo") { showCashMovementDialog(active, "IN") })
            content.addView(button("Registrar salida de efectivo") { showCashMovementDialog(active, "OUT") })
            content.addView(section("Arqueo y cierre"))
            val counted = field("Efectivo contado en USD", decimal = true)
            content.addView(label("Cuenta fÃ­sicamente el efectivo e introduce el total")); content.addView(counted)
            content.addView(button("Revisar y cerrar caja") {
                val actual = numberOrNull(counted.text.toString())
                if (actual == null || !actual.isFinite() || actual < 0.0) {
                    toast("Escribe el efectivo contado, igual o mayor que cero.")
                    return@button
                }
                val latestSessions = readCashSessions()
                val latestActive = currentOpenCashSession(latestSessions)
                if (latestActive == null || latestActive.optString("id") != id) {
                    toast("La sesiÃ³n de caja cambiÃ³. Actualiza la pantalla."); showCashManagement(); return@button
                }
                val latestMovements = readCashMovements()
                val expectedNow = expectedCash(latestActive, latestMovements)
                val difference = actual - expectedNow
                AlertDialog.Builder(this)
                    .setTitle("Confirmar cierre de caja")
                    .setMessage("Efectivo esperado: ${money(expectedNow)} USD\nEfectivo contado: ${money(actual)} USD\nDiferencia: ${money(difference)} USD\n\nEl cierre quedarÃ¡ registrado y no se podrÃ¡ reabrir desde esta pantalla.")
                    .setNegativeButton("Volver", null)
                    .setPositiveButton("Confirmar cierre") { _, _ ->
                        val freshSessions = readCashSessions()
                        val fresh = currentOpenCashSession(freshSessions)
                        if (fresh == null || fresh.optString("id") != id) {
                            toast("La caja ya no estÃ¡ abierta. Actualiza la pantalla."); showCashManagement(); return@setPositiveButton
                        }
                        val closedAt = System.currentTimeMillis()
                        fresh.put("status", "CLOSED"); fresh.put("closedAt", closedAt)
                        fresh.put("closedBy", user.optString("username")); fresh.put("expectedAmount", expectedNow)
                        fresh.put("countedAmount", actual); fresh.put("difference", difference)
                        val saved = prefs.edit().putString(CASH_SESSIONS_KEY, freshSessions.toString()).commit()
                        if (!saved) { toast("No se pudo guardar el cierre."); return@setPositiveButton }
                        logEvent(user.optString("username"), "CerrÃ³ caja $id; esperado ${money(expectedNow)} USD, contado ${money(actual)} USD, diferencia ${money(difference)} USD")
                        AlertDialog.Builder(this).setTitle("Caja cerrada")
                            .setMessage("Diferencia registrada: ${money(difference)} USD.\nEl cierre quedÃ³ guardado.")
                            .setPositiveButton("Aceptar") { _, _ -> showCashManagement() }.show()
                    }.show()
            })
        }

        content.addView(section("Historial de cierres"))
        var closedCount = 0
        for (i in sessions.length() - 1 downTo 0) {
            val session = sessions.optJSONObject(i) ?: continue
            if (session.optString("status") != "CLOSED") continue
            closedCount++
            content.addView(note(
                "${session.optString("id")} Â· ${formatDateTime(session.optLong("openedAt"))}\nCerrÃ³: ${session.optString("closedBy")} Â· ${formatDateTime(session.optLong("closedAt"))}\nEsperado: ${money(session.optDouble("expectedAmount"))} USD Â· Contado: ${money(session.optDouble("countedAmount"))} USD\nDiferencia: ${money(session.optDouble("difference"))} USD"
            ))
        }
        if (closedCount == 0) content.addView(note("TodavÃ­a no hay cierres de caja."))
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showCashMovementDialog(session: JSONObject, type: String) {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("No tienes autorizaciÃ³n para modificar la caja."); return }
        val amountField = field("Importe en USD", decimal = true)
        val reasonField = field(if (type == "IN") "Motivo de la entrada" else "Motivo de la salida")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 8, 28, 0)
            addView(label("Importe")); addView(amountField)
            addView(label("Motivo obligatorio")); addView(reasonField)
        }
        AlertDialog.Builder(this)
            .setTitle(if (type == "IN") "Entrada de efectivo" else "Salida de efectivo")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar movimiento", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val amount = numberOrNull(amountField.text.toString())
                        val reason = reasonField.text.toString().trim()
                        if (amount == null || !amount.isFinite() || amount <= 0.0 || reason.isBlank()) {
                            toast("Indica un importe mayor que cero y el motivo del movimiento.")
                            return@setOnClickListener
                        }
                        val sessions = readCashSessions()
                        val active = currentOpenCashSession(sessions)
                        if (active == null || active.optString("id") != session.optString("id")) {
                            toast("La caja ya no estÃ¡ abierta. Actualiza la pantalla."); dialog.dismiss(); showCashManagement(); return@setOnClickListener
                        }
                        val now = System.currentTimeMillis()
                        val movements = readCashMovements()
                        movements.put(JSONObject().apply {
                            put("id", "CM-$now-${(0..999).random()}"); put("sessionId", session.optString("id"))
                            put("type", type); put("amount", amount); put("note", reason)
                            put("timestamp", now); put("username", user.optString("username"))
                        })
                        val saved = prefs.edit().putString(CASH_MOVEMENTS_KEY, movements.toString()).commit()
                        if (!saved) { toast("No se pudo guardar el movimiento."); return@setOnClickListener }
                        logEvent(user.optString("username"), "RegistrÃ³ ${if (type == "IN") "entrada" else "salida"} de caja por ${money(amount)} USD: $reason")
                        dialog.dismiss(); showCashManagement()
                    }
                }
                dialog.show()
            }
    }

    // --------------------------------------------------
    // FINANZAS: REGISTROS Y RESUMEN ECONÃMICO
    // --------------------------------------------------

    private fun readFinanceRecords(): JSONArray = try {
        JSONArray(prefs.getString(FINANCE_RECORDS_KEY, "[]"))
    } catch (_: Exception) { JSONArray() }

    private fun saveFinanceRecords(records: JSONArray): Boolean =
        prefs.edit().putString(FINANCE_RECORDS_KEY, records.toString()).commit()

    private fun financeTypeLabel(type: String): String = when (type) {
        "PAYROLL" -> "Salario/comisiÃ³n"
        "TAX" -> "Pago de impuesto"
        "INVESTMENT" -> "InversiÃ³n/aporte"
        else -> "Gasto"
    }

    private fun showFinanceRecordForm(type: String) {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("La informaciÃ³n financiera estÃ¡ reservada a la administraciÃ³n."); showHome(); return }
        val amountField = field("Importe en USD", decimal = true)
        val categoryField = field(when (type) {
            "PAYROLL" -> "Nombre del trabajador y concepto"
            "TAX" -> "Tipo de impuesto u obligaciÃ³n"
            "INVESTMENT" -> "Tipo de inversiÃ³n o aporte"
            else -> "CategorÃ­a: alquiler, electricidad, transporte..."
        })
        val detailField = field("DescripciÃ³n o comprobante (opcional)")
        val workerField = if (type == "PAYROLL") field("Usuario del trabajador (opcional)") else null
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 8, 28, 0)
            addView(label("Importe en USD")); addView(amountField)
            addView(label("CategorÃ­a o destinatario")); addView(categoryField)
            if (workerField != null) { addView(label("Usuario del trabajador")); addView(workerField) }
            addView(label("Detalle")); addView(detailField)
        }
        AlertDialog.Builder(this).setTitle("Registrar ${financeTypeLabel(type).lowercase(Locale.ROOT)}")
            .setView(box).setNegativeButton("Cancelar", null).setPositiveButton("Guardar", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val amount = numberOrNull(amountField.text.toString())
                        val category = categoryField.text.toString().trim()
                        if (amount == null || !amount.isFinite() || amount <= 0.0 || category.isBlank()) {
                            toast("Indica un importe vÃ¡lido mayor que cero y una categorÃ­a o destinatario.")
                            return@setOnClickListener
                        }
                        val records = readFinanceRecords(); val now = System.currentTimeMillis()
                        records.put(JSONObject().apply {
                            put("id", "F-$now-${(0..999).random()}"); put("type", type)
                            put("amount", amount); put("category", category)
                            put("description", detailField.text.toString().trim())
                            put("workerUsername", workerField?.text?.toString()?.trim().orEmpty())
                            put("timestamp", now); put("createdBy", user.optString("username"))
                            put("currency", "USD")
                        })
                        if (!saveFinanceRecords(records)) { toast("No se pudo guardar el registro financiero."); return@setOnClickListener }
                        logEvent(user.optString("username"), "RegistrÃ³ ${financeTypeLabel(type)} por ${money(amount)} USD: $category")
                        dialog.dismiss(); showFinancialSummary()
                    }
                }
                dialog.show()
            }
    }

    // --------------------------------------------------
    // ETAPA 5: SALARIOS, COMISIONES Y LIQUIDACIONES
    // El salario fijo y la comisiÃ³n tienen calendarios independientes.
    // Las condiciones se versionan; cada liquidaciÃ³n conserva su importe histÃ³rico.
    // --------------------------------------------------

    private fun frequencyLabel(value: String): String = when (value) {
        "WEEKLY" -> "Semanal"
        "BIWEEKLY" -> "Quincenal"
        else -> "Mensual"
    }

    private fun frequencyOptions(): List<String> = listOf("Semanal", "Quincenal", "Mensual")

    private fun frequencyCode(label: String): String = when (label) {
        "Semanal" -> "WEEKLY"
        "Quincenal" -> "BIWEEKLY"
        else -> "MONTHLY"
    }

    private fun readCompensationHistory(username: String, role: String): JSONArray {
        if (role == ADMIN) {
            return try { JSONArray(prefs.getString(ADMIN_COMPENSATION_HISTORY_KEY, "[]")) }
            catch (_: Exception) { JSONArray() }
        }
        val users = readUsers()
        for (i in 0 until users.length()) {
            val worker = users.optJSONObject(i) ?: continue
            if (worker.optString("username").equals(username, true)) {
                return worker.optJSONArray("compensationHistory") ?: JSONArray()
            }
        }
        return JSONArray()
    }

    private fun compensationConfigAt(username: String, role: String, timestamp: Long): JSONObject {
        val history = readCompensationHistory(username, role)
        var selected: JSONObject? = null
        var selectedTime = Long.MIN_VALUE
        for (i in 0 until history.length()) {
            val item = history.optJSONObject(i) ?: continue
            val effective = item.optLong("effectiveFrom", 0L)
            if (effective <= timestamp && effective >= selectedTime) {
                selected = item
                selectedTime = effective
            }
        }
        return selected ?: JSONObject().apply {
            put("monthlySalaryUsd", 0.0)
            put("salaryFrequency", "MONTHLY")
            put("commissionPercent", 0.0)
            put("commissionFrequency", "MONTHLY")
            put("effectiveFrom", 0L)
        }
    }

    private fun showCompensationCenter() {
        val viewer = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(viewer)) { toast("La remuneraciÃ³n es informaciÃ³n reservada a la administraciÃ³n."); showHome(); return }
        baseScreen("Salarios, comisiones y liquidaciones", "ConfiguraciÃ³n individual Â· Importes internos en USD")
        content.addView(note("El salario fijo mensual y el calendario de pago del salario son independientes del porcentaje y del calendario de liquidaciÃ³n de comisiones. Las comisiones se calculan sobre la ganancia bruta: administradora sobre todas las ventas y cada trabajador sobre sus propias ventas. Solo se consideran ventas completadas o parcialmente devueltas con costo histÃ³rico disponible. Las devoluciones registradas antes de iniciar la liquidaciÃ³n reducen la base de comisiÃ³n. Si ya existe una liquidaciÃ³n iniciada, el sistema marca la venta para revisiÃ³n y ajuste manual."))
        content.addView(section("Administradora"))
        val adminConfig = compensationConfigAt("ADMIN", ADMIN, System.currentTimeMillis())
        content.addView(note("Salario mensual: ${money(adminConfig.optDouble("monthlySalaryUsd"))} USD Â· Pago ${frequencyLabel(adminConfig.optString("salaryFrequency", "MONTHLY"))}\nComisiÃ³n: ${money(adminConfig.optDouble("commissionPercent"))}% Â· LiquidaciÃ³n ${frequencyLabel(adminConfig.optString("commissionFrequency", "MONTHLY"))}"))
        content.addView(button("Configurar remuneraciÃ³n de la administradora") { showCompensationConfigDialog("ADMIN", ADMIN) })
        content.addView(button("Liquidar salario de la administradora") { showSettlementDialog("ADMIN", ADMIN, "SALARY") })
        content.addView(button("Liquidar comisiÃ³n de la administradora") { showSettlementDialog("ADMIN", ADMIN, "COMMISSION") })

        content.addView(section("Trabajadores"))
        val users = readUsers()
        var count = 0
        for (i in 0 until users.length()) {
            val worker = users.optJSONObject(i) ?: continue
            if (worker.optString("role") != WORKER) continue
            count++
            val username = worker.optString("username")
            val config = compensationConfigAt(username, WORKER, System.currentTimeMillis())
            content.addView(note("${worker.optString("displayName")} Â· @$username\nSalario mensual: ${money(config.optDouble("monthlySalaryUsd"))} USD Â· Pago ${frequencyLabel(config.optString("salaryFrequency", "MONTHLY"))}\nComisiÃ³n: ${money(config.optDouble("commissionPercent"))}% Â· LiquidaciÃ³n ${frequencyLabel(config.optString("commissionFrequency", "MONTHLY"))}"))
            content.addView(button("Configurar salario y comisiones de $username") { showCompensationConfigDialog(username, WORKER) })
            content.addView(button("Liquidar salario de $username") { showSettlementDialog(username, WORKER, "SALARY") })
            content.addView(button("Liquidar comisiÃ³n de $username") { showSettlementDialog(username, WORKER, "COMMISSION") })
        }
        if (count == 0) content.addView(note("TodavÃ­a no hay trabajadores registrados."))
        content.addView(section("Reglas de control"))
        content.addView(note("Los cambios se guardan con fecha y usuario que los aprobÃ³. Las liquidaciones con pagos registrados conservan el importe calculado originalmente. Se permiten pagos parciales y el sistema descuenta cada pago del saldo pendiente. Los perÃ­odos cerrados no se pueden pagar dos veces por encima de su saldo."))
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showCompensationConfigDialog(username: String, role: String) {
        if (!requireAdmin()) return
        val current = compensationConfigAt(username, role, System.currentTimeMillis())
        val salary = field("Salario fijo mensual en USD", decimal = true).apply {
            setText(if (current.optDouble("monthlySalaryUsd", 0.0) > 0.0) current.optDouble("monthlySalaryUsd").toString() else "")
        }
        val commission = field("Porcentaje de comisiÃ³n sobre ganancia bruta", decimal = true).apply {
            setText(if (current.optDouble("commissionPercent", 0.0) > 0.0) current.optDouble("commissionPercent").toString() else "")
        }
        val salaryFrequency = spinner(frequencyOptions()).apply {
            setSelection(frequencyOptions().indexOf(frequencyLabel(current.optString("salaryFrequency", "MONTHLY"))).coerceAtLeast(0))
        }
        val commissionFrequency = spinner(frequencyOptions()).apply {
            setSelection(frequencyOptions().indexOf(frequencyLabel(current.optString("commissionFrequency", "MONTHLY"))).coerceAtLeast(0))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 8, 28, 0)
            addView(note("Persona: ${if (role == ADMIN) "Administradora" else username}\nLa base de comisiÃ³n es siempre la ganancia bruta. No se asignan porcentajes ni salarios automÃ¡ticamente: introdÃºcelos segÃºn el acuerdo aprobado."))
            addView(label("Salario fijo mensual (USD)")); addView(salary)
            addView(label("Frecuencia de pago del salario")); addView(salaryFrequency)
            addView(label("Porcentaje de comisiÃ³n (%)")); addView(commission)
            addView(label("Frecuencia de liquidaciÃ³n de comisiÃ³n")); addView(commissionFrequency)
        }
        AlertDialog.Builder(this)
            .setTitle("Configurar remuneraciÃ³n")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Aprobar condiciones", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val salaryValue = if (salary.text.toString().isBlank()) 0.0 else numberOrNull(salary.text.toString())
                        val commissionValue = if (commission.text.toString().isBlank()) 0.0 else numberOrNull(commission.text.toString())
                        if (salaryValue == null || commissionValue == null || !salaryValue.isFinite() || !commissionValue.isFinite() || salaryValue < 0.0 || commissionValue < 0.0 || commissionValue > 100.0) {
                            toast("Revisa los importes. El salario no puede ser negativo y la comisiÃ³n debe estar entre 0 y 100 %.")
                            return@setOnClickListener
                        }
                        val now = System.currentTimeMillis()
                        val config = JSONObject().apply {
                            put("monthlySalaryUsd", salaryValue)
                            put("salaryFrequency", frequencyCode(salaryFrequency.selectedItem.toString()))
                            put("commissionPercent", commissionValue)
                            put("commissionFrequency", frequencyCode(commissionFrequency.selectedItem.toString()))
                            put("basis", "GROSS_PROFIT")
                            put("effectiveFrom", now)
                            put("approvedAt", now)
                            put("approvedBy", currentUser?.optString("username") ?: "")
                        }
                        val saved = if (role == ADMIN) {
                            val history = readCompensationHistory(username, role)
                            history.put(config)
                            prefs.edit().putString(ADMIN_COMPENSATION_HISTORY_KEY, history.toString()).commit()
                        } else {
                            val users = readUsers()
                            var target: JSONObject? = null
                            for (i in 0 until users.length()) {
                                val item = users.optJSONObject(i) ?: continue
                                if (item.optString("username").equals(username, true)) { target = item; break }
                            }
                            if (target == null) false else {
                                val history = target.optJSONArray("compensationHistory") ?: JSONArray()
                                history.put(config)
                                target.put("compensationHistory", history)
                                saveUsers(users)
                                true
                            }
                        }
                        if (!saved) { toast("No se pudo guardar la configuraciÃ³n."); return@setOnClickListener }
                        logEvent(currentUser?.optString("username") ?: "", "AprobÃ³ remuneraciÃ³n para ${if (role == ADMIN) "ADMIN" else username}: salario ${money(salaryValue)} USD mensual, pago ${frequencyLabel(config.optString("salaryFrequency"))}, comisiÃ³n ${money(commissionValue)}%, liquidaciÃ³n ${frequencyLabel(config.optString("commissionFrequency"))}")
                        dialog.dismiss()
                        showCompensationCenter()
                    }
                }
                dialog.show()
            }
    }

    private fun startOfDay(timestamp: Long): Calendar = Calendar.getInstance().apply {
        timeInMillis = timestamp
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }

    private fun periodFor(timestamp: Long, frequency: String): PayPeriod {
        val startCal = startOfDay(timestamp)
        when (frequency) {
            "WEEKLY" -> {
                val offset = (startCal.get(Calendar.DAY_OF_WEEK) + 5) % 7
                startCal.add(Calendar.DAY_OF_MONTH, -offset)
            }
            "BIWEEKLY" -> startCal.set(Calendar.DAY_OF_MONTH, if (startCal.get(Calendar.DAY_OF_MONTH) <= 15) 1 else 16)
            else -> startCal.set(Calendar.DAY_OF_MONTH, 1)
        }
        val endCal = startOfDay(startCal.timeInMillis)
        when (frequency) {
            "WEEKLY" -> endCal.add(Calendar.DAY_OF_MONTH, 6)
            "BIWEEKLY" -> if (startCal.get(Calendar.DAY_OF_MONTH) == 1) endCal.set(Calendar.DAY_OF_MONTH, 15) else endCal.set(Calendar.DAY_OF_MONTH, endCal.getActualMaximum(Calendar.DAY_OF_MONTH))
            else -> endCal.set(Calendar.DAY_OF_MONTH, endCal.getActualMaximum(Calendar.DAY_OF_MONTH))
        }
        endCal.set(Calendar.HOUR_OF_DAY, 23); endCal.set(Calendar.MINUTE, 59); endCal.set(Calendar.SECOND, 59); endCal.set(Calendar.MILLISECOND, 999)
        val label = "${SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(startCal.timeInMillis))} â ${SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(endCal.timeInMillis))}"
        return PayPeriod(startCal.timeInMillis, endCal.timeInMillis, label)
    }

    private fun closedPeriods(username: String, role: String, type: String): List<PayPeriod> {
        val history = readCompensationHistory(username, role)
        if (history.length() == 0) return emptyList()
        val frequencyKey = if (type == "SALARY") "salaryFrequency" else "commissionFrequency"
        val now = System.currentTimeMillis()
        val today = startOfDay(now).timeInMillis
        val orderedHistory = (0 until history.length())
            .mapNotNull { history.optJSONObject(it) }
            .sortedBy { it.optLong("effectiveFrom", Long.MAX_VALUE) }
        var cursor = today - 1L
        val result = mutableListOf<PayPeriod>()
        var guard = 0
        while (guard++ < 110) {
            val config = compensationConfigAt(username, role, cursor)
            if (config.optLong("effectiveFrom", 0L) <= 0L) break
            val frequency = config.optString(frequencyKey, "MONTHLY")
            val nominal = periodFor(cursor, frequency)
            var previousFrequency: String? = null
            var scheduleStart = 0L
            var nextEffective = Long.MAX_VALUE
            for (item in orderedHistory) {
                val effective = item.optLong("effectiveFrom", Long.MAX_VALUE)
                val itemFrequency = item.optString(frequencyKey, "MONTHLY")
                val changed = previousFrequency == null || itemFrequency != previousFrequency
                if (effective <= cursor) {
                    if (changed) scheduleStart = effective
                } else if (changed && nextEffective == Long.MAX_VALUE) {
                    nextEffective = effective
                }
                previousFrequency = itemFrequency
            }
            val periodStart = maxOf(nominal.start, startOfDay(scheduleStart).timeInMillis)
            var periodEnd = nominal.end
            if (nextEffective != Long.MAX_VALUE) {
                periodEnd = minOf(periodEnd, startOfDay(nextEffective).timeInMillis - 1L)
            }
            if (periodEnd >= today) {
                cursor = periodStart - 1L
                continue
            }
            if (periodEnd < periodStart) {
                cursor = periodStart - 1L
                continue
            }
            val label = "${SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(periodStart))} â ${SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(periodEnd))}"
            result.add(PayPeriod(periodStart, periodEnd, label))
            cursor = periodStart - 1L
            if (cursor < 1L) break
        }
        return result
    }

    private fun configuredPeriodAt(username: String, role: String, type: String, timestamp: Long): PayPeriod {
        val history = readCompensationHistory(username, role)
        val frequencyKey = if (type == "SALARY") "salaryFrequency" else "commissionFrequency"
        val config = compensationConfigAt(username, role, timestamp)
        val frequency = config.optString(frequencyKey, "MONTHLY")
        val nominal = periodFor(timestamp, frequency)
        val orderedHistory = (0 until history.length())
            .mapNotNull { history.optJSONObject(it) }
            .sortedBy { it.optLong("effectiveFrom", Long.MAX_VALUE) }
        var previousFrequency: String? = null
        var scheduleStart = 0L
        var nextEffective = Long.MAX_VALUE
        for (item in orderedHistory) {
            val effective = item.optLong("effectiveFrom", Long.MAX_VALUE)
            val itemFrequency = item.optString(frequencyKey, "MONTHLY")
            val changed = previousFrequency == null || itemFrequency != previousFrequency
            if (effective <= timestamp) {
                if (changed) scheduleStart = effective
            } else if (changed && nextEffective == Long.MAX_VALUE) {
                nextEffective = effective
            }
            previousFrequency = itemFrequency
        }
        val start = maxOf(nominal.start, startOfDay(scheduleStart).timeInMillis)
        val end = if (nextEffective == Long.MAX_VALUE) nominal.end else minOf(nominal.end, startOfDay(nextEffective).timeInMillis - 1L)
        val label = "${SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(start))} â ${SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(end))}"
        return PayPeriod(start, end, label)
    }

    private fun readPayrollSettlements(): JSONArray = try {
        JSONArray(prefs.getString(PAYROLL_SETTLEMENTS_KEY, "[]"))
    } catch (_: Exception) { JSONArray() }

    private fun settlementIndex(records: JSONArray, username: String, role: String, type: String, period: PayPeriod): Int {
        for (i in 0 until records.length()) {
            val item = records.optJSONObject(i) ?: continue
            if (item.optString("username") == username && item.optString("role") == role && item.optString("type") == type && item.optLong("periodStart") == period.start && item.optLong("periodEnd") == period.end) return i
        }
        return -1
    }

    private fun salaryAccrued(username: String, role: String, period: PayPeriod): Double {
        var total = 0.0
        val history = readCompensationHistory(username, role)
        val day = startOfDay(period.start)
        val last = startOfDay(period.end).timeInMillis
        var guard = 0
        while (day.timeInMillis <= last && guard++ < 40) {
            val dayStart = day.timeInMillis
            val nextDay = startOfDay(dayStart).apply { add(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
            val dayEnd = minOf(period.end, nextDay - 1L)
            val daysInMonth = day.getActualMaximum(Calendar.DAY_OF_MONTH).toDouble()
            var segmentStart = maxOf(dayStart, period.start)
            while (segmentStart <= dayEnd) {
                val config = compensationConfigAt(username, role, segmentStart)
                var nextEffective = Long.MAX_VALUE
                for (i in 0 until history.length()) {
                    val item = history.optJSONObject(i) ?: continue
                    val effective = item.optLong("effectiveFrom", Long.MAX_VALUE)
                    if (effective > segmentStart && effective < nextEffective) nextEffective = effective
                }
                val segmentEnd = if (nextEffective == Long.MAX_VALUE) dayEnd else minOf(dayEnd, nextEffective - 1L)
                val monthly = config.optDouble("monthlySalaryUsd", 0.0).coerceAtLeast(0.0)
                if (config.optLong("effectiveFrom", 0L) > 0L && segmentEnd >= segmentStart) {
                    val fractionOfDay = (segmentEnd - segmentStart + 1L).toDouble() / (dayEnd - dayStart + 1L).toDouble()
                    total += (monthly / daysInMonth) * fractionOfDay
                }
                segmentStart = segmentEnd + 1L
            }
            day.add(Calendar.DAY_OF_MONTH, 1)
        }
        return total
    }

    private fun commissionAccrued(username: String, role: String, period: PayPeriod): Pair<Double, Int> {
        val sales = readSales()
        var commission = 0.0
        var missingCost = 0
        for (i in 0 until sales.length()) {
            val sale = sales.optJSONObject(i) ?: continue
            val timestamp = sale.optLong("timestamp", 0L)
            val status = sale.optString("status")
            if (timestamp < period.start || timestamp > period.end || status !in setOf("COMPLETED", "PARTIALLY_RETURNED") || !isPaymentConfirmed(sale)) continue
            if (role != ADMIN && !sale.optString("sellerUsername").equals(username, true)) continue
            val items = sale.optJSONArray("items") ?: JSONArray()
            var cogs = 0.0
            var completeCost = items.length() > 0
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                if (!item.has("lineCost")) { completeCost = false; break }
                cogs += item.optDouble("lineCost", 0.0).coerceAtLeast(0.0)
            }
            if (!completeCost) { missingCost++; continue }
            val netRevenue = (sale.optDouble("total", 0.0) - sale.optDouble("returnedTotal", 0.0)).coerceAtLeast(0.0)
            val netCogs = (cogs - sale.optDouble("returnedCost", 0.0)).coerceAtLeast(0.0)
            val config = compensationConfigAt(username, role, timestamp)
            val rate = config.optDouble("commissionPercent", 0.0).coerceIn(0.0, 100.0)
            val grossProfit = netRevenue - netCogs
            commission += grossProfit * rate / 100.0
        }
        return commission.coerceAtLeast(0.0) to missingCost
    }

    private fun commissionCarryForward(username: String, role: String, period: PayPeriod): Double {
        val records = readPayrollSettlements()
        var total = 0.0
        for (i in 0 until records.length()) {
            val item = records.optJSONObject(i) ?: continue
            if (item.optString("username") != username || item.optString("role") != role || item.optString("type") != "COMMISSION") continue
            if (item.optLong("periodEnd", Long.MAX_VALUE) >= period.start) continue
            total += item.optDouble("overpaidAmount", 0.0).coerceAtLeast(0.0)
        }
        return total
    }

    private fun commissionNetAccrued(username: String, role: String, period: PayPeriod): Double {
        val gross = commissionAccrued(username, role, period).first
        return (gross - commissionCarryForward(username, role, period)).coerceAtLeast(0.0)
    }

    private fun consumeCommissionCarryForward(
        settlements: JSONArray, username: String, role: String, period: PayPeriod, grossAccrued: Double
    ): Pair<Double, JSONArray> {
        var remaining = grossAccrued.coerceAtLeast(0.0)
        var applied = 0.0
        val sources = JSONArray()
        for (i in 0 until settlements.length()) {
            val item = settlements.optJSONObject(i) ?: continue
            if (item.optString("username") != username || item.optString("role") != role || item.optString("type") != "COMMISSION") continue
            if (item.optLong("periodEnd", Long.MAX_VALUE) >= period.start) continue
            val oldBalance = item.optDouble("overpaidAmount", 0.0).coerceAtLeast(0.0)
            if (oldBalance <= 0.005 || remaining <= 0.005) continue
            val used = minOf(oldBalance, remaining)
            val newBalance = (oldBalance - used).coerceAtLeast(0.0)
            item.put("overpaidAmount", newBalance)
            if (newBalance <= 0.005) item.put("status", "COMPENSATED")
            item.put("carryForwardConsumedAt", System.currentTimeMillis())
            item.put("carryForwardConsumedByPeriodStart", period.start)
            sources.put(JSONObject().apply {
                put("settlementId", item.optString("id")); put("periodStart", item.optLong("periodStart"))
                put("periodEnd", item.optLong("periodEnd")); put("amount", used)
            })
            remaining -= used; applied += used
        }
        return applied to sources
    }

    private fun showSettlementDialog(username: String, role: String, type: String) {
        if (!requireAdmin()) return
        val periods = closedPeriods(username, role, type)
        if (periods.isEmpty()) {
            toast("No hay perÃ­odos cerrados disponibles. Comprueba que exista una configuraciÃ³n aprobada.")
            return
        }
        val records = readPayrollSettlements()
        val selector = spinner(periods.map { it.label })
        val summary = TextView(this).apply { textSize = 15f; setPadding(8, 14, 8, 14) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(label("PerÃ­odo cerrado")); addView(selector); addView(summary)
        }
        fun refreshSummary() {
            val period = periods[selector.selectedItemPosition.coerceIn(0, periods.lastIndex)]
            val index = settlementIndex(records, username, role, type, period)
            val existing = if (index >= 0) records.optJSONObject(index) else null
            val accrued = if (existing != null && existing.has("accruedAmount")) existing.optDouble("accruedAmount") else if (type == "SALARY") salaryAccrued(username, role, period) else commissionNetAccrued(username, role, period)
            val paid = existing?.optDouble("paidAmount", 0.0) ?: 0.0
            val pending = (accrued - paid).coerceAtLeast(0.0)
            val extra = if (type == "COMMISSION") {
                val missing = commissionAccrued(username, role, period).second
                if (missing > 0) "\nVentas excluidas por falta de costo histÃ³rico: $missing" else ""
            } else ""
            val overpaid = existing?.optDouble("overpaidAmount", (paid - accrued).coerceAtLeast(0.0)) ?: (paid - accrued).coerceAtLeast(0.0)
            val adjustmentNote = if (overpaid > 0.005) "\nPago en exceso por devoluciones/ajustes: ${money(overpaid)} USD Â· se compensarÃ¡ con comisiones futuras." else ""
            val carryAvailable = if (type == "COMMISSION" && existing == null) commissionCarryForward(username, role, period) else 0.0
            val carryNote = if (carryAvailable > 0.005) "\nCompensaciÃ³n pendiente de perÃ­odos anteriores: ${money(carryAvailable)} USD (se descontarÃ¡ automÃ¡ticamente)." else ""
            summary.text = "${if (type == "SALARY") "Salario fijo devengado" else "ComisiÃ³n sobre ganancia bruta"}: ${money(accrued)} USD\nPagado: ${money(paid)} USD\nPendiente: ${money(pending)} USD$adjustmentNote$carryNote$extra"
        }
        AlertDialog.Builder(this)
            .setTitle("Liquidar ${if (type == "SALARY") "salario" else "comisiÃ³n"} Â· ${if (role == ADMIN) "Administradora" else username}")
            .setView(box)
            .setNegativeButton("Cerrar", null)
            .setPositiveButton("Registrar pago", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    refreshSummary()
                    selector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                        override fun onNothingSelected(parent: AdapterView<*>?) {}
                        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { refreshSummary() }
                    }
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val period = periods[selector.selectedItemPosition.coerceIn(0, periods.lastIndex)]
                        val latest = readPayrollSettlements()
                        val index = settlementIndex(latest, username, role, type, period)
                        val existing = if (index >= 0) latest.optJSONObject(index) else null
                        val accrued = if (existing != null && existing.has("accruedAmount")) existing.optDouble("accruedAmount") else if (type == "SALARY") salaryAccrued(username, role, period) else commissionNetAccrued(username, role, period)
                        val paid = existing?.optDouble("paidAmount", 0.0) ?: 0.0
                        val remaining = (accrued - paid).coerceAtLeast(0.0)
                        if (remaining <= 0.005) {
                            val overpaid = existing?.optDouble("overpaidAmount", (paid - accrued).coerceAtLeast(0.0)) ?: (paid - accrued).coerceAtLeast(0.0)
                            toast(if (overpaid > 0.005) "Existe un pago en exceso de ${money(overpaid)} USD. No se registrarÃ¡ otro pago; se compensarÃ¡ con comisiones futuras." else "Este perÃ­odo ya estÃ¡ pagado completamente.")
                            refreshSummary(); return@setOnClickListener
                        }
                        showPayrollPaymentDialog(username, role, type, period, accrued, paid)
                        dialog.dismiss()
                    }
                }
                dialog.show()
            }
    }

    private fun showPayrollPaymentDialog(username: String, role: String, type: String, period: PayPeriod, accrued: Double, paidBefore: Double) {
        if (!requireAdmin()) return
        val remaining = (accrued - paidBefore).coerceAtLeast(0.0)
        val amount = field("Importe a pagar en USD", decimal = true).apply { setText(String.format(Locale.US, "%.2f", remaining)) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0)
            addView(note("PerÃ­odo: ${period.label}\nDevengado: ${money(accrued)} USD\nPagado anteriormente: ${money(paidBefore)} USD\nSaldo pendiente: ${money(remaining)} USD"))
            addView(label("Importe de este pago")); addView(amount)
        }
        AlertDialog.Builder(this).setTitle("Confirmar pago")
            .setView(box).setNegativeButton("Cancelar", null).setPositiveButton("Guardar pago", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val value = numberOrNull(amount.text.toString())
                        if (value == null || !value.isFinite() || value <= 0.0 || value > remaining + 0.005) {
                            toast("El pago debe ser mayor que cero y no puede superar el saldo pendiente.")
                            return@setOnClickListener
                        }
                        val settlements = readPayrollSettlements()
                        var index = settlementIndex(settlements, username, role, type, period)
                        val settlement: JSONObject
                        if (index >= 0) {
                            settlement = settlements.optJSONObject(index) ?: JSONObject()
                        } else {
                            val carry = if (type == "COMMISSION") consumeCommissionCarryForward(
                                settlements, username, role, period, commissionAccrued(username, role, period).first
                            ) else 0.0 to JSONArray()
                            settlement = JSONObject().apply {
                                put("id", "LIQ-${UUID.randomUUID()}")
                                put("username", username); put("role", role); put("type", type)
                                put("periodStart", period.start); put("periodEnd", period.end)
                                put("periodLabel", period.label); put("accruedAmount", accrued)
                                put("paidAmount", 0.0); put("payments", JSONArray())
                                put("createdAt", System.currentTimeMillis())
                                if (type == "COMMISSION") {
                                    put("grossAccruedAmount", commissionAccrued(username, role, period).first)
                                    put("carryForwardApplied", carry.first)
                                    put("carryForwardSources", carry.second)
                                }
                                settlements.put(this)
                                index = settlements.length() - 1
                            }
                        }
                        val payments = settlement.optJSONArray("payments") ?: JSONArray()
                        val now = System.currentTimeMillis()
                        payments.put(JSONObject().apply {
                            put("id", "P-${UUID.randomUUID()}"); put("amount", value)
                            put("timestamp", now); put("approvedBy", currentUser?.optString("username") ?: "")
                        })
                        val newPaid = settlement.optDouble("paidAmount", 0.0) + value
                        settlement.put("payments", payments); settlement.put("paidAmount", newPaid)
                        settlement.put("status", if (newPaid + 0.005 >= settlement.optDouble("accruedAmount")) "PAID" else "PARTIAL")
                        settlement.put("updatedAt", now)
                        if (index >= 0 && index < settlements.length()) settlements.put(index, settlement)
                        val finance = readFinanceRecords()
                        finance.put(JSONObject().apply {
                            put("id", "F-$now-${(0..999).random()}"); put("type", "PAYROLL")
                            put("amount", value); put("category", if (type == "SALARY") "Salario fijo" else "ComisiÃ³n")
                            put("description", "Pago ${if (type == "SALARY") "de salario" else "de comisiÃ³n"} Â· ${period.label} Â· liquidaciÃ³n ${settlement.optString("id")}")
                            put("workerUsername", if (role == ADMIN) "ADMIN" else username)
                            put("settlementId", settlement.optString("id")); put("periodStart", period.start); put("periodEnd", period.end)
                            put("timestamp", now); put("createdBy", currentUser?.optString("username") ?: ""); put("currency", "USD")
                        })
                        val saved = prefs.edit()
                            .putString(PAYROLL_SETTLEMENTS_KEY, settlements.toString())
                            .putString(FINANCE_RECORDS_KEY, finance.toString())
                            .commit()
                        if (!saved) { toast("No se pudo guardar el pago. No se confirmÃ³ la liquidaciÃ³n."); return@setOnClickListener }
                        logEvent(currentUser?.optString("username") ?: "", "RegistrÃ³ pago ${if (type == "SALARY") "de salario" else "de comisiÃ³n"} para ${if (role == ADMIN) "administradora" else username}: ${money(value)} USD Â· ${period.label}")
                        dialog.dismiss(); toast("Pago registrado. Saldo pendiente: ${money((accrued - newPaid).coerceAtLeast(0.0))} USD")
                        showCompensationCenter()
                    }
                }
                dialog.show()
            }
    }

    private fun showFinancialSummary() {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("El resumen financiero es exclusivo de administraciÃ³n."); showHome(); return }
        baseScreen("Resumen econÃ³mico", "Importes registrados en este dispositivo Â· USD")
        val sales = readSales(); val records = readFinanceRecords()
        var revenue = 0.0; var discounts = 0.0; var cogs = 0.0; var salesWithoutCost = 0
        for (i in 0 until sales.length()) {
            val sale = sales.optJSONObject(i) ?: continue
            if (sale.optString("status") !in setOf("COMPLETED", "PARTIALLY_RETURNED") || !isPaymentConfirmed(sale)) continue
            revenue += (sale.optDouble("total", 0.0) - sale.optDouble("returnedTotal", 0.0)).coerceAtLeast(0.0)
            discounts += sale.optDouble("discountAmount", 0.0).coerceAtLeast(0.0)
            val items = sale.optJSONArray("items") ?: JSONArray(); var saleHasCost = true
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                if (!item.has("lineCost")) { saleHasCost = false; continue }
                cogs += item.optDouble("lineCost", 0.0).coerceAtLeast(0.0)
            }
            cogs = (cogs - sale.optDouble("returnedCost", 0.0)).coerceAtLeast(0.0)
            if (!saleHasCost) salesWithoutCost++
        }
        var expenses = 0.0; var payroll = 0.0; var taxes = 0.0; var investments = 0.0
        for (i in 0 until records.length()) {
            val r = records.optJSONObject(i) ?: continue
            val amount = r.optDouble("amount", 0.0).coerceAtLeast(0.0)
            when (r.optString("type")) {
                "PAYROLL" -> payroll += amount
                "TAX" -> taxes += amount
                "INVESTMENT" -> investments += amount
                else -> expenses += amount
            }
        }
        val grossProfit = revenue - cogs
        val settlements = readPayrollSettlements()
        var settlementAccrued = 0.0
        var settlementPending = 0.0
        for (i in 0 until settlements.length()) {
            val settlement = settlements.optJSONObject(i) ?: continue
            val accrued = settlement.optDouble("accruedAmount", 0.0).coerceAtLeast(0.0)
            val paid = settlement.optDouble("paidAmount", 0.0).coerceAtLeast(0.0)
            settlementAccrued += accrued
            settlementPending += (accrued - paid).coerceAtLeast(0.0)
        }
        val operatingResult = grossProfit - expenses - payroll
        val afterTaxPayments = operatingResult - taxes
        content.addView(section("Ventas"))
        content.addView(note("Ventas netas registradas: ${money(revenue)} USD\nDescuentos aplicados: ${money(discounts)} USD\nCosto de mercancÃ­a vendida conocido: ${money(cogs)} USD"))
        content.addView(section("Resultado calculado"))
        content.addView(note("Margen bruto estimado: ${money(grossProfit)} USD\nGastos registrados: ${money(expenses)} USD\nSalarios y comisiones pagados: ${money(payroll)} USD\nDevengado en liquidaciones iniciadas: ${money(settlementAccrued)} USD\nSaldo pendiente de esas liquidaciones: ${money(settlementPending)} USD\nResultado antes de pagos de impuestos: ${money(operatingResult)} USD\nImpuestos pagados registrados: ${money(taxes)} USD\nResultado despuÃ©s de pagos registrados: ${money(afterTaxPayments)} USD"))
        content.addView(section("Inversiones y calidad de los datos"))
        content.addView(note("Inversiones/aportes registrados: ${money(investments)} USD\nVentas antiguas sin costo histÃ³rico guardado: $salesWithoutCost\nLas inversiones no se descuentan automÃ¡ticamente del resultado operativo."))
        if (salesWithoutCost > 0) content.addView(note("ATENCIÃN: el costo de mercancÃ­a de algunas ventas anteriores no quedÃ³ guardado. Por eso el resultado no representa todavÃ­a la ganancia real completa. Las ventas nuevas guardarÃ¡n una copia del costo unitario al momento de vender."))
        content.addView(note("Este resumen usa solo los registros guardados en este telÃ©fono. El devengado y saldo pendiente incluyen Ãºnicamente liquidaciones que ya se han abierto en el mÃ³dulo de remuneraciÃ³n; no son una estimaciÃ³n de perÃ­odos todavÃ­a no liquidados. No calcula obligaciones fiscales cubanas ni sincroniza estos datos entre dispositivos."))
        content.addView(button("Registrar gasto") { showFinanceRecordForm("EXPENSE") })
        content.addView(button("Administrar salarios, comisiones y liquidaciones") { showCompensationCenter() })
        content.addView(button("Registrar pago de impuesto") { showFinanceRecordForm("TAX") })
        content.addView(button("Registrar inversiÃ³n o aporte") { showFinanceRecordForm("INVESTMENT") })
        content.addView(button("Ver historial financiero") { showFinanceHistory() })
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showFinanceHistory() {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("El historial financiero es exclusivo de administraciÃ³n."); showHome(); return }
        baseScreen("Historial financiero", "Gastos, nÃ³minas, impuestos e inversiones registrados")
        val records = readFinanceRecords()
        if (records.length() == 0) content.addView(note("TodavÃ­a no hay registros financieros."))
        for (i in records.length() - 1 downTo 0) {
            val r = records.optJSONObject(i) ?: continue
            val worker = r.optString("workerUsername").takeIf { it.isNotBlank() }?.let { "\nTrabajador: $it" } ?: ""
            content.addView(note("${financeTypeLabel(r.optString("type"))} Â· ${r.optString("category")}\nImporte: ${money(r.optDouble("amount"))} USD\nFecha: ${formatDateTime(r.optLong("timestamp"))}$worker\n${r.optString("description")}\nRegistrado por: ${r.optString("createdBy")}"))
        }
        content.addView(button("Volver al resumen econÃ³mico") { showFinancialSummary() })
    }

    private fun showReports(days: Int) {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) {
            toast("Los informes generales y financieros estÃ¡n reservados a administraciÃ³n.")
            showHome()
            return
        }
        val periodLabel = when (days) { 7 -> "Ãltimos 7 dÃ­as"; 30 -> "Ãltimos 30 dÃ­as"; else -> "Todo el historial" }
        val now = System.currentTimeMillis()
        val start = if (days > 0) now - days.toLong() * 24L * 60L * 60L * 1000L else 0L
        val sales = readSales()
        val records = readFinanceRecords()
        var saleCount = 0
        var revenue = 0.0
        var discountTotal = 0.0
        var knownCost = 0.0
        var salesMissingCost = 0
        val products = linkedMapOf<String, Pair<Int, Double>>()
        val sellers = linkedMapOf<String, Pair<Int, Double>>()
        val paymentMethods = linkedMapOf<String, Pair<Int, Double>>()
        for (i in 0 until sales.length()) {
            val sale = sales.optJSONObject(i) ?: continue
            val timestamp = sale.optLong("timestamp", 0L)
            if (sale.optString("status") !in setOf("COMPLETED", "PARTIALLY_RETURNED") || timestamp < start || !isPaymentConfirmed(sale)) continue
            saleCount++
            val total = (sale.optDouble("total", 0.0) - sale.optDouble("returnedTotal", 0.0)).coerceAtLeast(0.0)
            revenue += total
            discountTotal += sale.optDouble("discountAmount", 0.0).coerceAtLeast(0.0)
            val seller = sale.optString("sellerName", sale.optString("sellerUsername", "Sin identificar"))
            val sellerOld = sellers[seller] ?: (0 to 0.0)
            sellers[seller] = (sellerOld.first + 1) to (sellerOld.second + total)
            val payment = sale.optString("paymentMethod", "No especificado").ifBlank { "No especificado" }
            val payOld = paymentMethods[payment] ?: (0 to 0.0)
            paymentMethods[payment] = (payOld.first + 1) to (payOld.second + total)
            var hasCost = true
            val items = sale.optJSONArray("items") ?: JSONArray()
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                val name = item.optString("name", "Producto sin nombre")
                val qty = (item.optInt("quantity", 0) - returnedQuantity(sale, item.optString("productId"))).coerceAtLeast(0)
                val originalQty = item.optInt("quantity", 0).coerceAtLeast(1)
                val lineTotal = (item.optDouble("lineTotal", item.optDouble("unitPrice", 0.0) * originalQty) - returnedAmountForProduct(sale, item.optString("productId"))).coerceAtLeast(0.0)
                val old = products[name] ?: (0 to 0.0)
                products[name] = (old.first + qty) to (old.second + lineTotal)
                if (item.has("lineCost")) knownCost += item.optDouble("lineCost", 0.0).coerceAtLeast(0.0)
                else hasCost = false
            }
            knownCost = (knownCost - sale.optDouble("returnedCost", 0.0)).coerceAtLeast(0.0)
            if (!hasCost) salesMissingCost++
        }
        var expenses = 0.0
        var payroll = 0.0
        var taxes = 0.0
        var investments = 0.0
        for (i in 0 until records.length()) {
            val record = records.optJSONObject(i) ?: continue
            if (record.optLong("timestamp", 0L) < start) continue
            val amount = record.optDouble("amount", 0.0).coerceAtLeast(0.0)
            when (record.optString("type")) {
                "PAYROLL" -> payroll += amount
                "TAX" -> taxes += amount
                "INVESTMENT" -> investments += amount
                else -> expenses += amount
            }
        }
        val gross = revenue - knownCost
        val operating = gross - expenses - payroll
        baseScreen("Informes y estadÃ­sticas", "$periodLabel Â· importes en USD Â· datos de este dispositivo")
        content.addView(section("Seleccionar perÃ­odo"))
        content.addView(button("Ãltimos 7 dÃ­as") { showReports(7) })
        content.addView(button("Ãltimos 30 dÃ­as") { showReports(30) })
        content.addView(button("Todo el historial") { showReports(0) })
        content.addView(section("Resumen de ventas"))
        content.addView(note("Ventas completadas: $saleCount\nIngresos netos registrados: ${money(revenue)} USD\nDescuentos aplicados: ${money(discountTotal)} USD\nCosto conocido de mercancÃ­a vendida: ${money(knownCost)} USD"))
        content.addView(section("Resultado econÃ³mico registrado"))
        content.addView(note("Margen bruto estimado: ${money(gross)} USD\nGastos: ${money(expenses)} USD\nSalarios y comisiones pagados: ${money(payroll)} USD\nResultado antes de impuestos pagados: ${money(operating)} USD\nImpuestos pagados: ${money(taxes)} USD\nInversiones/aportes: ${money(investments)} USD (no se restan como gasto operativo)"))
        content.addView(section("Productos mÃ¡s vendidos"))
        if (products.isEmpty()) content.addView(note("No hay ventas en este perÃ­odo."))
        products.entries.sortedByDescending { it.value.first }.take(10).forEachIndexed { index, entry ->
            content.addView(note("${index + 1}. ${entry.key}\nUnidades: ${entry.value.first} Â· Importe vendido: ${money(entry.value.second)} USD"))
        }
        content.addView(section("Ventas por trabajador"))
        if (sellers.isEmpty()) content.addView(note("No hay ventas registradas en este perÃ­odo."))
        sellers.entries.sortedByDescending { it.value.second }.forEach { entry ->
            content.addView(note("${entry.key}\nOperaciones: ${entry.value.first} Â· Total vendido: ${money(entry.value.second)} USD"))
        }
        content.addView(section("MÃ©todos de pago"))
        paymentMethods.forEach { entry ->
            content.addView(note("${entry.key}: ${entry.value.first} ventas Â· ${money(entry.value.second)} USD"))
        }
        content.addView(section("Calidad y lÃ­mites de los datos"))
        content.addView(note("Ventas que contienen al menos un artÃ­culo sin costo histÃ³rico: $salesMissingCost\nEl resultado es estimado y puede estar incompleto si faltan costos, gastos, salarios, impuestos o registros. Los informes no sustituyen la contabilidad ni calculan obligaciones fiscales cubanas."))
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showConfirmPaymentDialog(sale: JSONObject) {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("Solo la administraciÃ³n puede confirmar un pago."); return }
        if (isPaymentConfirmed(sale) || sale.optString("paymentStatus") != "PENDING") {
            toast("Este pago ya no estÃ¡ pendiente de confirmaciÃ³n."); return
        }
        val reference = field("Referencia de transferencia / comprobante")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(note("Verifica primero el ingreso en la cuenta o medio de pago externo. La aplicaciÃ³n no consulta el banco automÃ¡ticamente."))
            addView(label("Referencia obligatoria")); addView(reference)
        }
        AlertDialog.Builder(this).setTitle("Confirmar pago recibido")
            .setMessage("Venta ${sale.optString("id")} Â· ${money(sale.optDouble("total"))} USD Â· ${sale.optString("paymentMethod")}")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Confirmar", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val ref = reference.text.toString().trim()
                        if (ref.isBlank()) { toast("Escribe la referencia o identificador comprobado."); return@setOnClickListener }
                        val fresh = readSales()
                        val ix = (0 until fresh.length()).firstOrNull { fresh.optJSONObject(it)?.optString("id") == sale.optString("id") } ?: -1
                        val current = if (ix >= 0) fresh.optJSONObject(ix) else null
                        if (current == null || current.optString("paymentStatus") != "PENDING") {
                            toast("El pago cambiÃ³ o ya fue confirmado. Actualiza el historial."); dialog.dismiss(); showSalesHistory(); return@setOnClickListener
                        }
                        val now = System.currentTimeMillis()
                        current.put("paymentStatus", "CONFIRMED")
                        current.put("paymentReference", ref)
                        current.put("paymentConfirmedAt", now)
                        current.put("paymentConfirmedBy", user.optString("username"))
                        if (!prefs.edit().putString(SALES_KEY, fresh.toString()).commit()) {
                            toast("No se pudo guardar la confirmaciÃ³n. No repitas hasta revisar el historial."); return@setOnClickListener
                        }
                        logEvent(user.optString("username"), "ConfirmÃ³ pago de venta ${current.optString("id")} por ${money(current.optDouble("total"))} USD. Referencia: $ref")
                        dialog.dismiss(); toast("Pago confirmado. La venta podrÃ¡ incluirse en comisiones e informes."); showSalesHistory()
                    }
                }
                dialog.show()
            }
    }

    private fun showCancelPendingSaleDialog(sale: JSONObject) {
        val user = currentUser ?: run { showLogin(); return }
        if (!requireAdmin()) return
        if (sale.optString("paymentStatus") != "PENDING") { toast("Solo se pueden cancelar ventas con pago pendiente."); return }
        val sourceDeviceId = sale.optString("deviceId")
        val remoteDevice = sourceDeviceId.isNotBlank() && sourceDeviceId != getOrCreateDeviceId()
        val reason = field("Motivo obligatorio de cancelaciÃ³n")
        AlertDialog.Builder(this).setTitle("Cancelar venta sin pago confirmado")
            .setMessage("Se liberarÃ¡n las unidades y la venta quedarÃ¡ en el historial como cancelada. No se calcularÃ¡ comisiÃ³n.")
            .setView(reason)
            .setNegativeButton("Volver", null)
            .setPositiveButton("Cancelar venta", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val why = reason.text.toString().trim()
                        if (why.isBlank()) { toast("Escribe el motivo."); return@setOnClickListener }
                        val fresh = readSales()
                        val ix = (0 until fresh.length()).firstOrNull { fresh.optJSONObject(it)?.optString("id") == sale.optString("id") } ?: -1
                        val current = if (ix >= 0) fresh.optJSONObject(ix) else null
                        if (current == null || current.optString("paymentStatus") != "PENDING") {
                            toast("La venta cambiÃ³. No se modificÃ³ nada."); dialog.dismiss(); showSalesHistory(); return@setOnClickListener
                        }
                        val products = readProducts()
                        val reservations = readInventoryReservations()
                        val items = current.optJSONArray("items") ?: JSONArray()
                        for (j in 0 until items.length()) {
                            val item = items.optJSONObject(j) ?: continue
                            if (findProductIndex(products, item.optString("productId")) < 0) {
                                toast("Falta un producto de esta venta. No se cancelÃ³ ni se cambiÃ³ el inventario."); return@setOnClickListener
                            }
                            if (remoteDevice && (0 until reservations.length()).none { r -> reservations.optJSONObject(r)?.let { it.optString("deviceId") == sourceDeviceId && it.optString("productId") == item.optString("productId") } == true }) {
                                toast("No existe la reserva de una unidad vendida por ese telÃ©fono. No se cancelÃ³ nada."); return@setOnClickListener
                            }
                        }
                        val now = System.currentTimeMillis()
                        for (j in 0 until items.length()) {
                            val item = items.optJSONObject(j) ?: continue
                            val productId = item.optString("productId")
                            val qty = item.optInt("quantity", 0).coerceAtLeast(0)
                            val product = products.getJSONObject(findProductIndex(products, productId))
                            product.put("stock", product.optInt("stock", 0) + qty)
                            val moves = product.optJSONArray("stockMovements") ?: JSONArray()
                            moves.put(JSONObject().apply { put("type", "SALE_CANCEL"); put("saleId", current.optString("id")); put("quantity", qty); put("timestamp", now); put("username", user.optString("username")); put("reason", why) })
                            product.put("stockMovements", moves); product.put("updatedAt", now)
                            if (remoteDevice) for (r in 0 until reservations.length()) {
                                val reservation = reservations.optJSONObject(r) ?: continue
                                if (reservation.optString("deviceId") == sourceDeviceId && reservation.optString("productId") == productId) {
                                    reservation.put("quantity", reservation.optInt("quantity", 0) + qty); break
                                }
                            }
                        }
                        current.put("status", "CANCELLED_PENDING_PAYMENT")
                        current.put("paymentStatus", "CANCELLED")
                        current.put("cancelledAt", now); current.put("cancelledBy", user.optString("username")); current.put("cancellationReason", why)
                        val editor = prefs.edit().putString(PRODUCTS_KEY, products.toString()).putString(SALES_KEY, fresh.toString())
                        if (remoteDevice) editor.putString(INVENTORY_RESERVATIONS_KEY, reservations.toString())
                        if (!editor.commit()) { toast("No se pudo guardar la cancelaciÃ³n. Revisa antes de repetir."); return@setOnClickListener }
                        logEvent(user.optString("username"), "CancelÃ³ venta ${current.optString("id")} sin pago confirmado. Motivo: $why")
                        dialog.dismiss(); toast("Venta cancelada y existencias liberadas."); showSalesHistory()
                    }
                }
                dialog.show()
            }
    }

    private fun showVoidSaleDialog(sale: JSONObject) {
        val user = currentUser ?: run { showLogin(); return }
        if (!requireAdmin()) return
        if (!isPaymentConfirmed(sale) || sale.optString("status") !in setOf("COMPLETED", "PARTIALLY_RETURNED") ||
            (sale.optJSONArray("returns")?.length() ?: 0) > 0) {
            toast("Solo se puede anular una venta pagada y sin devoluciones previas. Para otros casos utiliza el flujo de devoluciÃ³n."); return
        }
        val sourceDeviceId = sale.optString("deviceId")
        val remoteDevice = sourceDeviceId.isNotBlank() && sourceDeviceId != getOrCreateDeviceId()
        val isCash = sale.optString("paymentMethod") == "Efectivo"
        if (remoteDevice && isCash) {
            toast("Esta versiÃ³n no permite anular desde aquÃ­ una venta en efectivo de otro telÃ©fono. No se modificÃ³ el inventario ni la caja."); return
        }
        val openSession = if (isCash) currentOpenCashSession(readCashSessions()) else null
        if (isCash && openSession == null) { toast("Abre la caja antes de anular y devolver una venta en efectivo."); return }
        val reason = field("Motivo obligatorio de anulaciÃ³n")
        AlertDialog.Builder(this).setTitle("Anular venta")
            .setMessage("Se restaurarÃ¡n las existencias. ${if (isCash) "El reembolso en efectivo se registrarÃ¡ como salida de caja." else "El reembolso quedarÃ¡ pendiente hasta que se compruebe la devoluciÃ³n del dinero."}")
            .setView(reason).setNegativeButton("Volver", null).setPositiveButton("Anular", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val why = reason.text.toString().trim()
                        if (why.isBlank()) { toast("Escribe el motivo."); return@setOnClickListener }
                        val fresh = readSales()
                        val ix = (0 until fresh.length()).firstOrNull { fresh.optJSONObject(it)?.optString("id") == sale.optString("id") } ?: -1
                        val current = if (ix >= 0) fresh.optJSONObject(ix) else null
                        if (current == null || !isPaymentConfirmed(current) || current.optString("status") !in setOf("COMPLETED", "PARTIALLY_RETURNED") || (current.optJSONArray("returns")?.length() ?: 0) > 0) {
                            toast("La venta cambiÃ³ o ya tiene devoluciones. No se anulÃ³."); return@setOnClickListener
                        }
                        val products = readProducts(); val reservations = readInventoryReservations(); val items = current.optJSONArray("items") ?: JSONArray()
                        for (j in 0 until items.length()) {
                            val item = items.optJSONObject(j) ?: continue
                            if (findProductIndex(products, item.optString("productId")) < 0) { toast("Falta un producto de la venta. No se anulÃ³."); return@setOnClickListener }
                            if (remoteDevice && (0 until reservations.length()).none { r -> reservations.optJSONObject(r)?.let { it.optString("deviceId") == sourceDeviceId && it.optString("productId") == item.optString("productId") } == true }) {
                                toast("No existe la reserva de un producto vendido por ese telÃ©fono. No se anulÃ³ nada."); return@setOnClickListener
                            }
                        }
                        val now = System.currentTimeMillis()
                        for (j in 0 until items.length()) {
                            val item = items.optJSONObject(j) ?: continue
                            val productId = item.optString("productId")
                            val qty = item.optInt("quantity", 0).coerceAtLeast(0)
                            val product = products.getJSONObject(findProductIndex(products, productId))
                            product.put("stock", product.optInt("stock", 0) + qty)
                            val moves = product.optJSONArray("stockMovements") ?: JSONArray()
                            moves.put(JSONObject().apply { put("type", "SALE_VOID"); put("saleId", current.optString("id")); put("quantity", qty); put("timestamp", now); put("username", user.optString("username")); put("reason", why) })
                            product.put("stockMovements", moves); product.put("updatedAt", now)
                            if (remoteDevice) for (r in 0 until reservations.length()) {
                                val reservation = reservations.optJSONObject(r) ?: continue
                                if (reservation.optString("deviceId") == sourceDeviceId && reservation.optString("productId") == productId) {
                                    reservation.put("quantity", reservation.optInt("quantity", 0) + qty); break
                                }
                            }
                        }
                        current.put("status", "VOIDED"); current.put("voidedAt", now); current.put("voidedBy", user.optString("username")); current.put("voidReason", why)
                        current.put("refundAmount", current.optDouble("total", 0.0)); current.put("refundMethod", current.optString("paymentMethod"))
                        current.put("refundStatus", if (isCash) "CONFIRMED" else "PENDING")
                        current.put("paymentStatus", if (isCash) "REFUNDED" else "REFUND_PENDING")
                        val editor = prefs.edit().putString(PRODUCTS_KEY, products.toString()).putString(SALES_KEY, fresh.toString())
                        if (remoteDevice) editor.putString(INVENTORY_RESERVATIONS_KEY, reservations.toString())
                        if (isCash && openSession != null) {
                            val movements = readCashMovements()
                            movements.put(JSONObject().apply { put("id", "CM-VOID-${current.optString("id")}"); put("sessionId", openSession.optString("id")); put("type", "REFUND"); put("amount", current.optDouble("total", 0.0)); put("note", "AnulaciÃ³n de venta ${current.optString("id")}"); put("saleId", current.optString("id")); put("timestamp", now); put("username", user.optString("username")) })
                            editor.putString(CASH_MOVEMENTS_KEY, movements.toString())
                        }
                        if (!editor.commit()) { toast("No se pudo guardar la anulaciÃ³n. Revisa antes de repetir."); return@setOnClickListener }
                        logEvent(user.optString("username"), "AnulÃ³ venta ${current.optString("id")}. Reembolso ${if (isCash) "en efectivo registrado" else "pendiente de transferencia"}. Motivo: $why")
                        dialog.dismiss(); toast(if (isCash) "Venta anulada y reembolso registrado en caja." else "Venta anulada. El reembolso electrÃ³nico quedÃ³ pendiente de confirmaciÃ³n."); showSalesHistory()
                    }
                }
                dialog.show()
            }
    }

    private fun showConfirmVoidRefundDialog(sale: JSONObject) {
        val user = currentUser ?: run { showLogin(); return }
        if (!requireAdmin()) return
        if (sale.optString("status") != "VOIDED" || sale.optString("refundStatus") != "PENDING") return
        val reference = field("Referencia del reembolso comprobado")
        AlertDialog.Builder(this).setTitle("Confirmar reembolso")
            .setMessage("Confirma solo despuÃ©s de verificar que el dinero fue devuelto al cliente.")
            .setView(reference).setNegativeButton("Cancelar", null).setPositiveButton("Marcar como reembolsado", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val ref = reference.text.toString().trim()
                        if (ref.isBlank()) { toast("La referencia es obligatoria."); return@setOnClickListener }
                        val fresh = readSales(); val ix = (0 until fresh.length()).firstOrNull { fresh.optJSONObject(it)?.optString("id") == sale.optString("id") } ?: -1
                        val current = if (ix >= 0) fresh.optJSONObject(ix) else null
                        if (current == null || current.optString("refundStatus") != "PENDING") { toast("El reembolso ya cambiÃ³."); return@setOnClickListener }
                        current.put("refundStatus", "CONFIRMED"); current.put("paymentStatus", "REFUNDED"); current.put("refundReference", ref); current.put("refundConfirmedAt", System.currentTimeMillis()); current.put("refundConfirmedBy", user.optString("username"))
                        if (!prefs.edit().putString(SALES_KEY, fresh.toString()).commit()) { toast("No se pudo guardar la confirmaciÃ³n."); return@setOnClickListener }
                        logEvent(user.optString("username"), "ConfirmÃ³ reembolso de venta anulada ${current.optString("id")}. Referencia: $ref")
                        dialog.dismiss(); showSalesHistory()
                    }
                }
                dialog.show()
            }
    }

    private fun showConfirmReturnRefundDialog(sale: JSONObject, returnId: String) {
        val user = currentUser ?: run { showLogin(); return }
        if (!requireAdmin()) return
        val reference = field("Referencia del reembolso comprobado")
        AlertDialog.Builder(this).setTitle("Confirmar reembolso de devoluciÃ³n")
            .setMessage("Confirma solo despuÃ©s de verificar la devoluciÃ³n del dinero al cliente.")
            .setView(reference).setNegativeButton("Cancelar", null).setPositiveButton("Confirmar", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val ref = reference.text.toString().trim()
                        if (ref.isBlank()) { toast("La referencia es obligatoria."); return@setOnClickListener }
                        val fresh = readSales(); val ix = (0 until fresh.length()).firstOrNull { fresh.optJSONObject(it)?.optString("id") == sale.optString("id") } ?: -1
                        val current = if (ix >= 0) fresh.optJSONObject(ix) else null
                        val returns = current?.optJSONArray("returns")
                        val record = returns?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.firstOrNull { it.optString("id") == returnId } }
                        if (current == null || record == null || record.optString("refundStatus") != "PENDING") { toast("El reembolso ya cambiÃ³ o no existe."); return@setOnClickListener }
                        record.put("refundStatus", "CONFIRMED"); record.put("refundReference", ref); record.put("refundConfirmedAt", System.currentTimeMillis()); record.put("refundConfirmedBy", user.optString("username"))
                        if (!prefs.edit().putString(SALES_KEY, fresh.toString()).commit()) { toast("No se pudo guardar la confirmaciÃ³n."); return@setOnClickListener }
                        logEvent(user.optString("username"), "ConfirmÃ³ reembolso $returnId de venta ${current.optString("id")}. Referencia: $ref")
                        dialog.dismiss(); showSalesHistory()
                    }
                }
                dialog.show()
            }
    }

    private fun showSalesHistory() {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("El historial general estÃ¡ reservado a la administraciÃ³n."); showHome(); return }
        baseScreen("Historial de ventas", "Ventas registradas en este dispositivo Â· pagos y reembolsos")
        val sales = readSales()
        if (sales.length() == 0) content.addView(note("TodavÃ­a no hay ventas registradas."))
        for (i in sales.length() - 1 downTo 0) {
            val sale = sales.optJSONObject(i) ?: continue
            val items = sale.optJSONArray("items") ?: JSONArray()
            val names = (0 until items.length()).mapNotNull { j -> items.optJSONObject(j)?.let { "${it.optString("name")} x${it.optInt("quantity")}" } }.joinToString(", ")
            val subtotal = sale.optDouble("subtotal", sale.optDouble("total"))
            val discount = sale.optDouble("discountAmount", 0.0)
            val discountLabel = if (discount > 0.0) "\nDescuento: ${sale.optString("discountName", "PromociÃ³n")} Â· ${money(discount)} USD" else ""
            val adjustmentWarning = if (sale.optBoolean("commissionAdjustmentRequired")) "\nATENCIÃN: revisar ajuste de comisiÃ³n ya liquidada." else ""
            val saleStateLabel = when (sale.optString("status")) {
                "RETURNED" -> "DEVUELTA"; "PARTIALLY_RETURNED" -> "DEVOLUCIÃN PARCIAL"
                "VOIDED" -> "ANULADA"; "CANCELLED_PENDING_PAYMENT" -> "CANCELADA Â· SIN PAGO"
                else -> "COMPLETADA"
            }
            content.addView(note("Venta: ${sale.optString("id")}\nFecha: ${formatDateTime(sale.optLong("timestamp"))}\nVendedor: ${sale.optString("sellerName")}\nSubtotal: ${money(subtotal)} USD$discountLabel\nTotal: ${money(sale.optDouble("total"))} ${sale.optString("currency", "USD")}\nDevuelto: ${money(sale.optDouble("returnedTotal", 0.0))} USD\nEstado: $saleStateLabel\nPago: ${sale.optString("paymentMethod")} Â· ${paymentStatusLabel(sale)}\nArtÃ­culos: $names$adjustmentWarning"))
            content.addView(button("Ver / compartir recibo") { showSaleReceipt(sale) })
            if (sale.optString("paymentStatus") == "PENDING") {
                content.addView(button("Confirmar pago recibido") { showConfirmPaymentDialog(sale) })
                if (user.optString("role") == ADMIN) content.addView(button("Cancelar venta sin pago") { showCancelPendingSaleDialog(sale) })
            }
            if (isPaymentConfirmed(sale) && (sale.optString("status") == "COMPLETED" || sale.optString("status") == "PARTIALLY_RETURNED")) {
                content.addView(button("Registrar devoluciÃ³n") { showSaleReturnDialog(sale) })
                if (user.optString("role") == ADMIN && (sale.optJSONArray("returns")?.length() ?: 0) == 0) {
                    content.addView(button("Anular venta") { showVoidSaleDialog(sale) })
                }
            }
            if (user.optString("role") == ADMIN && sale.optString("status") == "VOIDED" && sale.optString("refundStatus") == "PENDING") {
                content.addView(button("Confirmar reembolso de anulaciÃ³n") { showConfirmVoidRefundDialog(sale) })
            }
            val returnRecords = sale.optJSONArray("returns") ?: JSONArray()
            for (r in 0 until returnRecords.length()) {
                val record = returnRecords.optJSONObject(r) ?: continue
                if (record.optString("refundStatus") == "PENDING") {
                    content.addView(note("DevoluciÃ³n ${record.optString("id")} Â· Reembolso pendiente: ${money(record.optDouble("refundAmount"))} USD"))
                    if (user.optString("role") == ADMIN) content.addView(button("Confirmar reembolso ${record.optString("id")}") { showConfirmReturnRefundDialog(sale, record.optString("id")) })
                }
            }
        }
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showMySales() {
        val user = currentUser ?: run { showLogin(); return }
        if (!hasPermission(user, "MY_SALES")) { toast("No tienes permiso para consultar tus ventas."); showHome(); return }
        baseScreen("Mis ventas y comisiones", "Solo se muestran las ventas de tu propia cuenta")
        val sales = readSales(); var count = 0; var total = 0.0; var pendingPayments = 0
        for (i in 0 until sales.length()) {
            val sale = sales.optJSONObject(i) ?: continue
            if (sale.optString("sellerUsername") == user.optString("username")) {
                if (isPaymentConfirmed(sale) && sale.optString("status") in setOf("COMPLETED", "PARTIALLY_RETURNED")) { count++; total += sale.optDouble("total", 0.0) }
                else if (sale.optString("paymentStatus") == "PENDING") pendingPayments++
            }
        }
        val config = compensationConfigAt(user.optString("username"), WORKER, System.currentTimeMillis())
        val currentPeriod = configuredPeriodAt(user.optString("username"), WORKER, "COMMISSION", System.currentTimeMillis())
        val summary = user.optJSONObject("commissionSummary")
        val commissionStatus = if (config.optDouble("commissionPercent", 0.0) <= 0.0) {
            "La administradora todavÃ­a no ha configurado tu porcentaje de comisiÃ³n."
        } else if (summary != null && summary.optLong("periodStart") == currentPeriod.start && summary.optLong("periodEnd") == currentPeriod.end) {
            "ComisiÃ³n estimada del perÃ­odo: ${money(summary.optDouble("commissionEstimate"))} USD\nPagado: ${money(summary.optDouble("paidAmount"))} USD Â· Pendiente: ${money(summary.optDouble("pendingAmount"))} USD\nCompensaciÃ³n aplicada en este perÃ­odo: ${money(summary.optDouble("carryForwardApplied"))} USD\nCompensaciÃ³n aÃºn pendiente: ${money(summary.optDouble("carryForwardAvailable"))} USD\nCÃ¡lculo recibido: ${formatDateTime(summary.optLong("calculatedAt"))}"
        } else if (summary != null) {
            "Ãltimo cÃ¡lculo recibido: ${summary.optString("periodLabel")} Â· ${money(summary.optDouble("commissionEstimate"))} USD. Solicita una nueva transferencia para actualizar el perÃ­odo actual."
        } else {
            "La comisiÃ³n se calcularÃ¡ en el telÃ©fono de la administradora cuando reciba tus ventas. Se actualizarÃ¡ en la prÃ³xima transferencia."
        }
        val missingCostNote = if (summary != null && summary.optInt("missingCostSales") > 0) "\nVentas excluidas por falta de costo histÃ³rico: ${summary.optInt("missingCostSales")}." else ""
        content.addView(note("Ventas con pago confirmado: $count\nPagos pendientes de verificaciÃ³n: $pendingPayments\nImporte vendido confirmado: ${money(total)} USD\nSalario fijo mensual configurado: ${money(config.optDouble("monthlySalaryUsd"))} USD\nComisiÃ³n pactada: ${money(config.optDouble("commissionPercent"))}% sobre ganancia bruta\n$commissionStatus$missingCostNote"))
        for (i in sales.length() - 1 downTo 0) {
            val sale = sales.optJSONObject(i) ?: continue
            if (sale.optString("sellerUsername") == user.optString("username")) content.addView(note("${sale.optString("id")} Â· ${formatDateTime(sale.optLong("timestamp"))}\nTotal: ${money(sale.optDouble("total"))} USD Â· ${sale.optString("paymentMethod")} Â· ${paymentStatusLabel(sale)}"))
        }
        content.addView(button("Volver al panel") { showHome() })
    }

    // --------------------------------------------------
    // GESTIÃN DE TRABAJADORES
    // --------------------------------------------------

    private fun showWorkers() {
        if (!requireAdmin()) return

        baseScreen("Trabajadores", "Cuentas, permisos individuales y delegaciÃ³n temporal")
        content.addView(section("Crear trabajador"))

        val display = field("Nombre del trabajador")
        val username = field("Nombre de usuario")
        val password = field("ContraseÃ±a inicial (mÃ­nimo 8 caracteres)", password = true)
        content.addView(label("Nombre")); content.addView(display)
        content.addView(label("Usuario")); content.addView(username)
        content.addView(label("ContraseÃ±a inicial")); content.addView(password)
        content.addView(note("Selecciona ahora los mÃ³dulos que tendrÃ¡ esta persona. Puedes modificarlos mÃ¡s adelante."))

        val checks = linkedMapOf<String, CheckBox>()
        for ((key, title) in workerPermissionModules) {
            val check = CheckBox(this).apply { text = title; isChecked = key == INVENTORY || key == PRICE }
            checks[key] = check
            content.addView(check)
        }

        content.addView(button("Crear cuenta y guardar permisos") {
            val name = display.text.toString().trim()
            val userName = username.text.toString().trim()
            val pass = password.text.toString()
            if (name.isBlank() || !userName.matches(Regex("[A-Za-z0-9._-]{3,32}")) || pass.length < 8) {
                toast("Revisa el nombre, el usuario y la contraseÃ±a. El usuario debe tener 3 a 32 caracteres vÃ¡lidos y la contraseÃ±a al menos 8 caracteres.")
                return@button
            }
            val users = readUsers()
            for (i in 0 until users.length()) {
                if (users.optJSONObject(i)?.optString("username")?.equals(userName, true) == true) {
                    toast("Ese nombre de usuario ya existe.")
                    return@button
                }
            }
            val permissions = JSONArray()
            for ((key, check) in checks) if (check.isChecked) permissions.put(key)
            val newWorker = makeUser(userName, name, WORKER, pass, permissions)
            users.put(newWorker)
            saveUsers(users)
            logEvent(currentUser?.optString("username") ?: "", "CreÃ³ trabajador $userName con ${permissions.length()} permisos")
            toast("Trabajador creado con ${permissions.length()} mÃ³dulos asignados.")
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
            val selectedNames = permissionModules.filter { contains(permissions, it.first) }.map { it.second }
            val until = worker.optLong("temporaryAdminUntil", 0L)
            val delegated = active && until > System.currentTimeMillis()
            val delegationText = if (delegated) "\nADMINISTRACIÃN TEMPORAL ACTIVA hasta ${formatDateTime(until)}" else ""
            content.addView(note(
                "${worker.optString("displayName")} Â· @${worker.optString("username")} Â· ${if (active) "Activo" else "Desactivado"}$delegationText\nMÃ³dulos (${selectedNames.size}): ${if (selectedNames.isEmpty()) "Ninguno" else selectedNames.joinToString(", ")}"
            ))
            content.addView(button(if (active) "Desactivar cuenta" else "Activar cuenta") {
                worker.put("active", !active)
                if (!active) worker.put("temporaryAdminUntil", 0L)
                replaceUser(users, worker); saveUsers(users)
                logEvent(currentUser?.optString("username") ?: "", "${if (active) "DesactivÃ³" else "ActivÃ³"} ${worker.optString("username")}")
                showWorkers()
            })
            content.addView(button("Editar mÃ³dulos y permisos") { editPermissions(worker) })
            content.addView(button("Configurar salario y comisiones") { showCompensationConfigDialog(worker.optString("username"), WORKER) })
            content.addView(button("${if (delegated) "Revocar" else "Conceder"} administraciÃ³n temporal") {
                if (delegated) revokeTemporaryAdministration(worker) else grantTemporaryAdministration(worker)
            })
            content.addView(button("Restablecer contraseÃ±a") { resetWorkerPassword(worker) })
        }
        if (count == 0) content.addView(note("TodavÃ­a no hay trabajadores registrados."))
        content.addView(note("La administraciÃ³n temporal concede acceso a los mÃ³dulos operativos y financieros, pero no permite cambiar la cuenta principal ni concederse permisos permanentes. La revocaciÃ³n y el vencimiento se registran."))
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun editPermissions(worker: JSONObject) {
        if (!requireAdmin()) return
        val keys = workerPermissionModules.map { it.first }
        val choices = workerPermissionModules.map { it.second }.toTypedArray()
        val currentPermissions = worker.optJSONArray("permissions") ?: JSONArray()
        val selected = BooleanArray(keys.size) { index -> contains(currentPermissions, keys[index]) }
        AlertDialog.Builder(this)
            .setTitle("MÃ³dulos de ${worker.optString("displayName")}")
            .setMultiChoiceItems(choices, selected) { _, which, checked -> selected[which] = checked }
            .setPositiveButton("Guardar permisos") { _, _ ->
                val permissions = JSONArray()
                for (i in keys.indices) if (selected[i]) permissions.put(keys[i])
                worker.put("permissions", permissions)
                val users = readUsers(); replaceUser(users, worker); saveUsers(users)
                logEvent(currentUser?.optString("username") ?: "", "ActualizÃ³ mÃ³dulos de ${worker.optString("username")}")
                toast("Permisos actualizados.")
                showWorkers()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun grantTemporaryAdministration(worker: JSONObject) {
        if (!requireAdmin()) return
        if (!worker.optBoolean("active", true)) {
            toast("Activa la cuenta antes de conceder una delegaciÃ³n.")
            return
        }
        val hoursInput = field("DuraciÃ³n en horas (1 a 720)", decimal = false).apply { setText("24") }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 8, 28, 0)
            addView(note("La delegaciÃ³n comienza al confirmar y vence automÃ¡ticamente. Puedes revocarla antes de tiempo."))
            addView(hoursInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Delegar administraciÃ³n de la tienda")
            .setMessage("Trabajadora: ${worker.optString("displayName")}")
            .setView(box)
            .setPositiveButton("Activar delegaciÃ³n") { _, _ ->
                val hours = hoursInput.text.toString().trim().toIntOrNull()
                if (hours == null || hours !in 1..720) {
                    toast("Indica una duraciÃ³n entre 1 y 720 horas.")
                    return@setPositiveButton
                }
                val expiry = System.currentTimeMillis() + hours * 60L * 60L * 1000L
                worker.put("temporaryAdminUntil", expiry)
                val users = readUsers(); replaceUser(users, worker); saveUsers(users)
                logEvent(currentUser?.optString("username") ?: "", "ConcediÃ³ administraciÃ³n temporal a ${worker.optString("username")} por $hours horas; vence ${formatDateTime(expiry)}")
                toast("DelegaciÃ³n activada por $hours horas.")
                showWorkers()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun revokeTemporaryAdministration(worker: JSONObject) {
        if (!requireAdmin()) return
        worker.put("temporaryAdminUntil", 0L)
        val users = readUsers(); replaceUser(users, worker); saveUsers(users)
        logEvent(currentUser?.optString("username") ?: "", "RevocÃ³ administraciÃ³n temporal de ${worker.optString("username")}")
        toast("DelegaciÃ³n revocada.")
        showWorkers()
    }

    private fun resetWorkerPassword(worker: JSONObject) {
        if (!requireAdmin()) return

        val newPassword = field("Nueva contraseÃ±a", password = true)
        val confirm = field("Repetir contraseÃ±a", password = true)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(newPassword)
            addView(confirm)
        }

        AlertDialog.Builder(this)
            .setTitle("Restablecer contraseÃ±a")
            .setMessage("Cuenta: ${worker.optString("username")}")
            .setView(layout)
            .setPositiveButton("Guardar") { _, _ ->
                val p = newPassword.text.toString()

                if (p.length < 8 || p != confirm.text.toString()) {
                    toast("La contraseÃ±a debe tener 8 caracteres y coincidir.")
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
                replacement.put("temporaryAdminUntil", 0L)

                val users = readUsers()
                replaceUser(users, replacement)
                saveUsers(users)

                // Un restablecimiento autorizado tambiÃ©n libera un bloqueo local previo.
                val key = lockKey(worker.optString("username"))
                prefs.edit()
                    .remove(key + "_attempts")
                    .remove(key + "_until")
                    .apply()

                logEvent(
                    currentUser?.optString("username") ?: "",
                    "RestableciÃ³ contraseÃ±a de ${worker.optString("username")}"
                )

                toast("ContraseÃ±a restablecida.")
                showWorkers()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // --------------------------------------------------
    // CAMBIO DE CONTRASEÃA PERSONAL
    // --------------------------------------------------

    private fun changeOwnPassword() {
        val user = currentUser ?: return

        val oldPassword = field("ContraseÃ±a actual", password = true)
        val newPassword = field("Nueva contraseÃ±a", password = true)
        val confirm = field("Repetir nueva contraseÃ±a", password = true)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(oldPassword)
            addView(newPassword)
            addView(confirm)
        }

        AlertDialog.Builder(this)
            .setTitle("Cambiar contraseÃ±a")
            .setView(layout)
            .setPositiveButton("Guardar") { _, _ ->
                if (!verifyPassword(
                    oldPassword.text.toString(),
                    user.optString("salt"),
                    user.optString("passwordHash")
                )) {
                    toast("La contraseÃ±a actual no es correcta.")
                    return@setPositiveButton
                }

                val p = newPassword.text.toString()

                if (p.length < 8 || p != confirm.text.toString()) {
                    toast("La nueva contraseÃ±a debe tener 8 caracteres y coincidir.")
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
                replacement.put("temporaryAdminUntil", user.optLong("temporaryAdminUntil", 0L))

                val users = readUsers()
                replaceUser(users, replacement)
                saveUsers(users)

                currentUser = replacement

                logEvent(
                    user.optString("username"),
                    "CambiÃ³ su contraseÃ±a"
                )

                toast("ContraseÃ±a actualizada.")
                showHome()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // --------------------------------------------------
    // PRODUCTOS: SE CONSERVA LA CLAVE ORIGINAL
    // --------------------------------------------------

    private fun showProductForm(productId: String? = null) {
        if (!requireStoreManager()) return

        val products = readProducts()
        var existingIndex = -1
        var existing: JSONObject? = null
        if (productId != null) {
            for (i in 0 until products.length()) {
                val item = products.optJSONObject(i) ?: continue
                if (item.optString("id") == productId) {
                    existingIndex = i
                    existing = item
                    break
                }
            }
        }
        val editing = existing != null
        baseScreen(
            if (editing) "Editar producto" else "Registrar producto",
            "Datos de identificaciÃ³n y valoraciÃ³n en USD. La existencia se controla por entradas de mercancÃ­a."
        )

        val name = field("DescripciÃ³n del producto").apply { setText(existing?.optString("name") ?: "") }
        val code = field("CÃ³digo interno o cÃ³digo de barras").apply { setText(existing?.optString("code") ?: "") }
        val categoryItems = allProductCategories()
        val category = spinner(categoryItems).apply {
            val selected = categoryItems.indexOf(existing?.optString("category"))
            if (selected >= 0) setSelection(selected)
        }
        val conditionItems = listOf("Nuevo", "Segunda mano")
        val condition = spinner(conditionItems).apply {
            val selected = conditionItems.indexOf(existing?.optString("condition"))
            if (selected >= 0) setSelection(selected)
        }
        val lot = field("Paca o lote de procedencia (opcional)").apply { setText(existing?.optString("lot") ?: "") }
        val quantity = field(if (editing) "Existencia actual (solo referencia)" else "Cantidad inicial de unidades", decimal = true).apply {
            setText(if (editing) existing?.optInt("stock", 0).toString() else "0")
            isEnabled = !editing
        }
        val cost = field("Costo unitario en USD", decimal = true).apply {
            setText(if (editing) existing?.optDouble("cost", 0.0).toString() else "")
        }
        val markup = field("Recargo (%)", decimal = true).apply {
            setText(existing?.optDouble("markup", 50.0)?.toString() ?: "50")
        }
        val costChangeReason = field("Motivo obligatorio si cambias el costo")
        val preview = TextView(this).apply { textSize = 16f; setTextColor(0xFF7A1642.toInt()) }

        content.addView(label("DescripciÃ³n")); content.addView(name)
        content.addView(label("CÃ³digo / barras")); content.addView(code)
        content.addView(label("CategorÃ­a")); content.addView(category)
        content.addView(button("Crear una categorÃ­a personalizada") { showAddCategoryDialog() })
        content.addView(label("Estado de la mercancÃ­a")); content.addView(condition)
        content.addView(label("Paca o lote")); content.addView(lot)
        if (!editing) {
            content.addView(label("Cantidad inicial")); content.addView(quantity)
        } else {
            content.addView(note("Para aumentar o reducir existencias utiliza los movimientos de inventario. No cambies la cantidad desde la ficha del producto."))
        }
        content.addView(label("Costo unitario en USD")); content.addView(cost)
        if (editing) {
            content.addView(label("Motivo del cambio de costo (si corresponde)"))
            content.addView(costChangeReason)
        }
        content.addView(label("Recargo (%)")); content.addView(markup)
        content.addView(preview)

        content.addView(button("Calcular precio de venta") {
            val c = numberOrNull(cost.text.toString())
            val m = numberOrNull(markup.text.toString())
            if (c == null || m == null || c < 0 || m < 0) {
                toast("Introduce un costo y recargo vÃ¡lidos."); return@button
            }
            preview.text = "Precio calculado: ${money(c * (1 + m / 100))} USD"
        })

        content.addView(button(if (editing) "Guardar cambios" else "Guardar producto") {
            val productName = name.text.toString().trim()
            val productCode = code.text.toString().trim()
            val c = numberOrNull(cost.text.toString())
            val m = numberOrNull(markup.text.toString())
            val initialQty = numberOrNull(quantity.text.toString()) ?: 0.0
            if (productName.isBlank() || c == null || m == null || !c.isFinite() || !m.isFinite() || !initialQty.isFinite() || c < 0 || m < 0 || initialQty < 0 || initialQty % 1.0 != 0.0) {
                toast("Revisa la descripciÃ³n, cantidad, costo y recargo."); return@button
            }
            if (productCode.isNotBlank()) {
                for (i in 0 until products.length()) {
                    val other = products.optJSONObject(i) ?: continue
                    if (other.optString("code").equals(productCode, true) && other.optString("id") != existing?.optString("id")) {
                        toast("Ese cÃ³digo ya estÃ¡ asignado a otro producto."); return@button
                    }
                }
            }
            val previousCost = existing?.optDouble("cost", 0.0) ?: 0.0
            val costChanged = editing && kotlin.math.abs(previousCost - c) > 0.0000001
            val costReason = costChangeReason.text.toString().trim()
            if (costChanged && costReason.isBlank()) {
                toast("Explica el motivo del cambio de costo para guardar el historial."); return@button
            }
            val saved = existing ?: JSONObject().apply {
                put("id", "PR-${System.currentTimeMillis()}")
                put("stock", initialQty.toInt())
                put("stockMovements", JSONArray())
                put("createdAt", System.currentTimeMillis())
            }
            saved.put("name", productName)
            saved.put("code", productCode)
            saved.put("category", category.selectedItem.toString())
            saved.put("condition", condition.selectedItem.toString())
            saved.put("lot", lot.text.toString().trim())
            saved.put("cost", c)
            if (costChanged) appendCostHistory(saved, previousCost, c, costReason)
            else if (!editing) appendCostHistory(saved, 0.0, c, "Costo inicial al crear el producto")
            saved.put("markup", m)
            saved.put("price", c * (1 + m / 100))
            saved.put("updatedAt", System.currentTimeMillis())
            if (!editing && initialQty.toInt() > 0) {
                val movements = saved.optJSONArray("stockMovements") ?: JSONArray()
                movements.put(JSONObject().apply {
                    put("type", "INITIAL")
                    put("quantity", initialQty.toInt())
                    put("totalCost", c * initialQty)
                    put("unitCost", c)
                    put("lot", lot.text.toString().trim())
                    put("timestamp", System.currentTimeMillis())
                })
                saved.put("stockMovements", movements)
            }
            if (editing) products.put(existingIndex, saved) else products.put(saved)
            if (!saveProducts(products)) {
                toast("No se pudo guardar el producto. No se confirmÃ³ el cambio."); return@button
            }
            logEvent(currentUser?.optString("username") ?: "", if (editing) "EditÃ³ producto $productName" else "RegistrÃ³ producto $productName con existencia inicial ${initialQty.toInt()}")
            toast(if (editing) "Producto actualizado." else "Producto registrado.")
            showInventory()
        })
        content.addView(button("Volver al inventario") { showInventory() })
    }

    private fun showInventory() {
        val user = currentUser ?: run { showLogin(); return }
        val admin = isStoreManager(user)
        val canViewInventory = admin || hasPermission(user, INVENTORY)
        val canViewPrices = admin || hasPermission(user, PRICE)
        // Costos, mÃ¡rgenes y valoraciÃ³n financiera nunca se muestran a trabajadores.
        val canViewCosts = admin
        val canViewMargins = admin
        if (!canViewInventory && !canViewPrices) {
            toast("No tienes permiso para consultar inventario ni precios."); showHome(); return
        }
        baseScreen(
            if (canViewInventory) "Inventario" else "Consulta de precios",
            when {
                admin -> "Vista administrativa Â· Existencias, lotes y valoraciÃ³n"
                canViewInventory && canViewPrices -> "Vista de trabajador Â· Inventario y precios autorizados"
                canViewInventory -> "Vista de trabajador Â· Inventario sin precios"
                else -> "Vista de trabajador Â· Solo precios de venta"
            }
        )
        val products = readProducts()
        var totalUnits = 0
        var totalValue = 0.0
        for (i in 0 until products.length()) {
            val p = products.optJSONObject(i) ?: continue
            val stock = p.optInt("stock", 0).coerceAtLeast(0)
            totalUnits += stock
            totalValue += stock * p.optDouble("cost", 0.0)
        }
        content.addView(note("Productos registrados: ${products.length()}\nUnidades disponibles: $totalUnits" + if (canViewCosts) "\nValor del inventario a costo: ${money(totalValue)} USD" else ""))
        if (products.length() == 0) content.addView(note("TodavÃ­a no hay productos registrados."))
        for (i in products.length() - 1 downTo 0) {
            val p = products.optJSONObject(i) ?: continue
            val details = buildString {
                append(p.optString("name")); append("\n")
                append("CÃ³digo: ").append(p.optString("code").ifBlank { "Sin cÃ³digo" }); append("\n")
                append(p.optString("category")).append(" Â· ").append(p.optString("condition")); append("\n")
                if (p.optString("lot").isNotBlank()) append("Paca/lote: ${p.optString("lot")}\n")
                append("Existencia: ${p.optInt("stock", 0)} unidades")
                if (canViewCosts) append("\nCosto unitario: ${money(p.optDouble("cost"))} USD")
                if (canViewMargins) append("\nRecargo: ${money(p.optDouble("markup"))}%")
                if (canViewPrices) append("\nPrecio de venta: ${money(p.optDouble("price"))} USD")
            }
            content.addView(note(details))
            val id = p.optString("id")
            if (admin && id.isNotBlank()) {
                content.addView(button("AÃ±adir mercancÃ­a / actualizar costo") { showAddStock(id) })
                content.addView(button("Editar ficha del producto") { showProductForm(id) })
                content.addView(button("Historial de costos") { showCostHistory(id) })
                content.addView(button("Ajustar existencia") { showStockAdjustment(id) })
            }
        }
        if (admin) {
            content.addView(button("Registrar producto nuevo") { showProductForm() })
            content.addView(button("Registrar paca y distribuir su costo") { showBatchDistribution() })
            content.addView(button("Historial de pacas") { showBatchHistory() })
        }
        content.addView(button("Volver al menÃº") { showHome() })
    }

    private fun showAddStock(productId: String) {
        if (!requireStoreManager()) return
        val products = readProducts()
        val index = (0 until products.length()).firstOrNull { products.optJSONObject(it)?.optString("id") == productId } ?: run { showInventory(); return }
        val p = products.optJSONObject(index) ?: run { showInventory(); return }
        val rate = currentUsdCupRate()
        baseScreen("Entrada de mercancÃ­a", p.optString("name"))
        val qty = field("Cantidad de unidades recibidas", decimal = true)
        val currency = spinner(listOf("USD", "CUP"))
        val batchCost = field("Costo total asignado a estas unidades", decimal = true)
        val lot = field("Paca o lote de procedencia").apply { setText(p.optString("lot")) }
        val rateText = if (rate > 0.0) "Tasa vigente: 1 USD = ${money(rate)} CUP" else "No hay tasa configurada. Para registrar una compra en CUP, configura primero la tasa USD/CUP."
        val info = note("Existencia actual: ${p.optInt("stock", 0)} unidades\nCosto promedio actual: ${money(p.optDouble("cost"))} USD\n$rateText")
        content.addView(info); content.addView(label("Cantidad recibida")); content.addView(qty)
        content.addView(label("Moneda en que se pagÃ³ esta parte del costo")); content.addView(currency)
        content.addView(label("Costo total asignado a estas unidades")); content.addView(batchCost)
        content.addView(note("Registra aquÃ­ la parte del costo que corresponde a este producto. Se guardarÃ¡n el importe original, la moneda y la tasa usada; el costo interno se convertirÃ¡ a USD."))
        content.addView(label("Paca/lote")); content.addView(lot)
        content.addView(button("Registrar entrada y recalcular costo promedio") {
            val q = numberOrNull(qty.text.toString())
            val totalOriginal = numberOrNull(batchCost.text.toString())
            val selectedCurrency = currency.selectedItem?.toString() ?: "USD"
            val oldQty = p.optInt("stock", 0).coerceAtLeast(0)
            val oldCost = p.optDouble("cost", 0.0).coerceAtLeast(0.0)
            val lotId = lot.text.toString().trim()
            if (q == null || totalOriginal == null || !q.isFinite() || !totalOriginal.isFinite() || q <= 0 || q % 1.0 != 0.0 || totalOriginal < 0 || lotId.isBlank()) {
                toast("La cantidad debe ser un entero mayor que cero, el costo vÃ¡lido y el lote identificado."); return@button
            }
            if (selectedCurrency == "CUP" && rate <= 0.0) {
                toast("Configura una tasa USD/CUP antes de registrar una compra en CUP."); return@button
            }
            val factor = if (selectedCurrency == "CUP") 1.0 / rate else 1.0
            val totalCostUsd = totalOriginal * factor
            val newQty = q.toInt()
            val newStock = oldQty + newQty
            val incomingUnitCost = totalCostUsd / newQty
            val averageCost = if (newStock == 0) incomingUnitCost else ((oldQty * oldCost) + totalCostUsd) / newStock
            val now = System.currentTimeMillis()
            val batchId = "ENT-$now"
            p.put("stock", newStock)
            p.put("cost", averageCost)
            if (kotlin.math.abs(oldCost - averageCost) > 0.0000001) {
                appendCostHistory(p, oldCost, averageCost, "Costo promedio tras entrada $lotId")
            }
            val movements = p.optJSONArray("stockMovements") ?: JSONArray()
            movements.put(JSONObject().apply {
                put("type", "PURCHASE"); put("batchId", batchId)
                put("quantity", newQty); put("totalCost", totalCostUsd)
                put("unitCost", incomingUnitCost); put("lot", lotId)
                put("purchaseCurrency", selectedCurrency); put("totalCostOriginal", totalOriginal)
                if (rate > 0.0) put("exchangeRateUsdCup", rate)
                put("timestamp", now)
            })
            p.put("stockMovements", movements)
            p.put("lot", lotId)
            p.put("price", averageCost * (1 + p.optDouble("markup", 50.0) / 100))
            p.put("updatedAt", now)
            val batches = try { JSONArray(prefs.getString(BATCHES_KEY, "[]")) } catch (_: Exception) { JSONArray() }
            val allocation = JSONObject().apply {
                put("productId", p.optString("id")); put("productName", p.optString("name"))
                put("quantity", newQty); put("allocatedCost", totalCostUsd)
                put("unitCost", incomingUnitCost); put("allocatedCostOriginal", totalOriginal)
                put("purchaseCurrency", selectedCurrency)
            }
            batches.put(JSONObject().apply {
                put("id", batchId); put("lot", lotId)
                put("purchaseCost", totalCostUsd); put("extraCost", 0.0); put("totalCost", totalCostUsd)
                put("purchaseOriginal", totalOriginal); put("extraOriginal", 0.0); put("totalOriginal", totalOriginal)
                put("purchaseCurrency", selectedCurrency)
                if (rate > 0.0) { put("exchangeRateUsdCup", rate); put("totalCostCUP", totalCostUsd * rate) }
                put("totalUnits", newQty); put("allocations", JSONArray().put(allocation))
                put("timestamp", now); put("createdBy", currentUser?.optString("username") ?: "")
                put("allocationMethod", "ASIGNACION_MANUAL_PRODUCTO")
            })
            if (!saveProductsAndBatches(products, batches)) {
                toast("No se pudo guardar la entrada. No se confirmÃ³ ningÃºn cambio."); return@button
            }
            logEvent(currentUser?.optString("username") ?: "", "Entrada de $newQty unidades de ${p.optString("name")}; lote $lotId; costo original ${money(totalOriginal)} $selectedCurrency; costo promedio ${money(averageCost)} USD")
            toast("Entrada registrada con su moneda y tasa histÃ³rica.")
            showInventory()
        })
        content.addView(button("Cancelar") { showInventory() })
    }


    private fun currentUsdCupRate(): Double = prefs.getString(EXCHANGE_RATE_KEY, "")?.toDoubleOrNull() ?: 0.0

    private fun showExchangeRateManagement() {
        if (!requireAdmin()) return
        val current = currentUsdCupRate()
        baseScreen("Tasa de cambio USD/CUP", "La tasa expresa cuÃ¡ntos CUP equivalen a 1 USD.")
        content.addView(note(if (current > 0.0) "Tasa vigente: 1 USD = ${money(current)} CUP" else "TodavÃ­a no hay una tasa configurada. Debes establecerla antes de registrar la primera paca."))
        val rateInput = field("CUP por cada 1 USD", decimal = true).apply { if (current > 0.0) setText(current.toString()) }
        content.addView(label("Nueva tasa de cambio")); content.addView(rateInput)
        content.addView(note("Al guardar una tasa nueva, las compras anteriores no se convierten otra vez. Cada paca conserva el importe original, la moneda y la tasa usada ese dÃ­a. Esta tasa no modifica por sÃ­ sola los precios de venta existentes."))
        content.addView(button("Guardar tasa vigente") {
            val rate = numberOrNull(rateInput.text.toString())
            if (rate == null || !rate.isFinite() || rate <= 0.0) {
                toast("Introduce una tasa vÃ¡lida mayor que cero."); return@button
            }
            val now = System.currentTimeMillis()
            val history = try { JSONArray(prefs.getString(EXCHANGE_HISTORY_KEY, "[]")) } catch (_: Exception) { JSONArray() }
            history.put(JSONObject().apply {
                put("rate", rate); put("timestamp", now)
                put("createdBy", currentUser?.optString("username") ?: "")
                put("previousRate", current)
            })
            val saved = prefs.edit().putString(EXCHANGE_RATE_KEY, rate.toString())
                .putString(EXCHANGE_HISTORY_KEY, history.toString()).commit()
            if (!saved) { toast("No se pudo guardar la tasa."); return@button }
            logEvent(currentUser?.optString("username") ?: "", "ActualizÃ³ tasa USD/CUP: 1 USD = ${money(rate)} CUP")
            toast("Tasa guardada correctamente.")
            showExchangeRateManagement()
        })
        content.addView(section("Historial de tasas"))
        val history = try { JSONArray(prefs.getString(EXCHANGE_HISTORY_KEY, "[]")) } catch (_: Exception) { JSONArray() }
        if (history.length() == 0) content.addView(note("AÃºn no hay cambios de tasa registrados."))
        for (i in history.length() - 1 downTo 0) {
            val item = history.optJSONObject(i) ?: continue
            content.addView(note("${formatDateTime(item.optLong("timestamp"))}\n1 USD = ${money(item.optDouble("rate"))} CUP\nRegistrÃ³: ${item.optString("createdBy")}"))
        }
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showBatchDistribution() {
        if (!requireStoreManager()) return
        val products = readProducts()
        if (products.length() == 0) {
            toast("Primero registra los productos que contiene la paca.")
            showProductForm()
            return
        }
        val rate = currentUsdCupRate()
        if (rate <= 0.0) {
            AlertDialog.Builder(this).setTitle("Falta configurar la tasa")
                .setMessage("Antes de registrar pacas debes establecer la tasa USD/CUP vigente.")
                .setPositiveButton("Configurar tasa") { _, _ -> showExchangeRateManagement() }
                .setNegativeButton("Cancelar", null).show()
            return
        }
        baseScreen("Registrar paca y distribuir costo", "Selecciona la moneda de compra. La tasa vigente se guardarÃ¡ como dato histÃ³rico de esta paca.")
        val lot = field("CÃ³digo o nombre de la paca")
        val currency = spinner(listOf("USD", "CUP"))
        val rateNote = note("Tasa aplicada: 1 USD = ${money(rate)} CUP. El costo interno de inventario se conserva en USD.")
        val totalCost = field("Costo de compra de la paca", decimal = true)
        val transport = field("Transporte y otros costos adicionales (opcional)", decimal = true).apply { setText("0") }
        content.addView(label("IdentificaciÃ³n de la paca")); content.addView(lot)
        content.addView(label("Moneda en que se pagÃ³ la paca y sus costos adicionales")); content.addView(currency)
        content.addView(rateNote)
        content.addView(label("Costo de compra")); content.addView(totalCost)
        content.addView(label("Costos adicionales en la misma moneda")); content.addView(transport)
        content.addView(note("Para cada producto indica cuÃ¡ntas unidades llegaron. El valor estimado unitario sirve Ãºnicamente para repartir proporcionalmente el costo: por ejemplo, un abrigo puede recibir mÃ¡s costo que una media. No es el precio de venta. Usa la misma moneda seleccionada."))
        data class Allocation(val product: JSONObject, val qty: EditText, val value: EditText)
        val rows = mutableListOf<Allocation>()
        for (i in 0 until products.length()) {
            val product = products.optJSONObject(i) ?: continue
            val rowTitle = label("${product.optString("name")} Â· ${product.optString("category")}")
            val qty = field("Unidades recibidas", decimal = true).apply { setText("0") }
            val value = field("Valor relativo estimado por unidad", decimal = true).apply { setText("0") }
            content.addView(rowTitle); content.addView(qty); content.addView(value)
            rows.add(Allocation(product, qty, value))
        }
        content.addView(button("Distribuir costo y guardar paca") {
            val lotId = lot.text.toString().trim()
            val purchaseOriginal = numberOrNull(totalCost.text.toString())
            val extraOriginal = numberOrNull(transport.text.toString()) ?: 0.0
            val selectedCurrency = currency.selectedItem?.toString() ?: "USD"
            if (lotId.isBlank() || purchaseOriginal == null || !purchaseOriginal.isFinite() || purchaseOriginal <= 0.0 || !extraOriginal.isFinite() || extraOriginal < 0.0) {
                toast("Indica el nombre de la paca y costos vÃ¡lidos."); return@button
            }
            val parsed = rows.mapNotNull { r ->
                val q = numberOrNull(r.qty.text.toString()) ?: 0.0
                val v = numberOrNull(r.value.text.toString()) ?: 0.0
                if (!q.isFinite() || !v.isFinite() || q < 0 || q % 1.0 != 0.0 || v < 0) null else Triple(r, q.toInt(), v)
            }
            if (parsed.size != rows.size || parsed.none { it.second > 0 }) {
                toast("Revisa las cantidades y valores estimados. Debe existir al menos un artÃ­culo."); return@button
            }
            val factor = if (selectedCurrency == "CUP") 1.0 / rate else 1.0
            val purchaseUsd = purchaseOriginal * factor
            val extraUsd = extraOriginal * factor
            val totalUsd = purchaseUsd + extraUsd
            val totalOriginal = purchaseOriginal + extraOriginal
            val totalUnits = parsed.sumOf { it.second }
            val activeValues = parsed.filter { it.second > 0 }.map { it.third }
            val hasRelativeValues = activeValues.any { it > 0.0 }
            if (hasRelativeValues && activeValues.any { it <= 0.0 }) {
                toast("Para repartir por valor, introduce un valor positivo en cada producto con unidades. Si no los conoces, deja todos en cero para repartir por unidades."); return@button
            }
            val weights = parsed.map { (_, q, v) -> if (q == 0) 0.0 else if (hasRelativeValues) q * v else q.toDouble() }
            val weightSum = weights.sum()
            if (weightSum <= 0.0 || !totalUsd.isFinite()) { toast("No se pudo calcular la distribuciÃ³n."); return@button }
            val batchId = "PAC-${System.currentTimeMillis()}"
            val allocations = JSONArray()
            parsed.forEachIndexed { idx, (r, q, _) ->
                if (q <= 0) return@forEachIndexed
                val product = r.product
                val allocatedCostUsd = totalUsd * weights[idx] / weightSum
                val incomingUnitUsd = allocatedCostUsd / q
                val oldQty = product.optInt("stock", 0).coerceAtLeast(0)
                val oldCost = product.optDouble("cost", 0.0).coerceAtLeast(0.0)
                val newQty = oldQty + q
                val average = ((oldQty * oldCost) + allocatedCostUsd) / newQty
                if (kotlin.math.abs(oldCost - average) > 0.0000001) {
                    appendCostHistory(product, oldCost, average, "Costo promedio tras registrar paca $lotId")
                }
                product.put("stock", newQty); product.put("cost", average)
                product.put("price", average * (1 + product.optDouble("markup", 50.0) / 100.0))
                product.put("lot", lotId); product.put("updatedAt", System.currentTimeMillis())
                val movements = product.optJSONArray("stockMovements") ?: JSONArray()
                movements.put(JSONObject().apply {
                    put("type", "BATCH_PURCHASE"); put("batchId", batchId); put("quantity", q)
                    put("totalCost", allocatedCostUsd); put("unitCost", incomingUnitUsd); put("lot", lotId)
                    put("purchaseCurrency", selectedCurrency); put("exchangeRateUsdCup", rate)
                    put("allocatedCostOriginal", allocatedCostUsd / factor); put("timestamp", System.currentTimeMillis())
                })
                product.put("stockMovements", movements)
                allocations.put(JSONObject().apply {
                    put("productId", product.optString("id")); put("productName", product.optString("name"))
                    put("quantity", q); put("allocatedCost", allocatedCostUsd); put("unitCost", incomingUnitUsd)
                    put("allocatedCostOriginal", allocatedCostUsd / factor); put("purchaseCurrency", selectedCurrency)
                })
            }
            val batches = try { JSONArray(prefs.getString(BATCHES_KEY, "[]")) } catch (_: Exception) { JSONArray() }
            batches.put(JSONObject().apply {
                put("id", batchId); put("lot", lotId)
                put("purchaseCost", purchaseUsd); put("extraCost", extraUsd); put("totalCost", totalUsd)
                put("purchaseOriginal", purchaseOriginal); put("extraOriginal", extraOriginal)
                put("totalOriginal", totalOriginal); put("purchaseCurrency", selectedCurrency)
                put("exchangeRateUsdCup", rate); put("totalCostCUP", totalUsd * rate)
                put("totalUnits", totalUnits); put("allocations", allocations)
                put("timestamp", System.currentTimeMillis()); put("createdBy", currentUser?.optString("username") ?: "")
                put("allocationMethod", "VALOR_RELATIVO_O_UNIDADES")
            })
            if (!saveProductsAndBatches(products, batches)) {
                toast("No se pudo guardar la paca y sus existencias. La operaciÃ³n no se confirmÃ³."); return@button
            }
            logEvent(currentUser?.optString("username") ?: "", "RegistrÃ³ paca $lotId por ${money(totalOriginal)} $selectedCurrency (equivalente ${money(totalUsd)} USD) con tasa ${money(rate)} CUP/USD; $totalUnits unidades")
            toast("Paca guardada. Costo convertido a USD y distribuido.")
            showInventory()
        })
        content.addView(button("Cancelar") { showInventory() })
    }

    private fun showBatchHistory() {
        if (!requireStoreManager()) return
        baseScreen("Historial de pacas", "Se conserva la moneda y tasa originales de cada compra.")
        val batches = try { JSONArray(prefs.getString(BATCHES_KEY, "[]")) } catch (_: Exception) { JSONArray() }
        if (batches.length() == 0) content.addView(note("TodavÃ­a no hay pacas registradas con distribuciÃ³n automÃ¡tica."))
        for (i in batches.length() - 1 downTo 0) {
            val b = batches.optJSONObject(i) ?: continue
            val date = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(b.optLong("timestamp")))
            val currency = b.optString("purchaseCurrency", "USD")
            val original = if (b.has("totalOriginal")) b.optDouble("totalOriginal") else b.optDouble("totalCost")
            val rateLine = when {
                b.has("exchangeRateUsdCup") -> "\nTasa histÃ³rica: 1 USD = ${money(b.optDouble("exchangeRateUsdCup"))} CUP"
                currency == "USD" -> "\nCompra en USD: no necesitÃ³ conversiÃ³n de moneda."
                else -> "\nRegistro anterior: no conserva una tasa histÃ³rica."
            }
            val details = StringBuilder("Paca: ${b.optString("lot")}\nFecha: $date\nCosto total original: ${money(original)} $currency$rateLine\nEquivalente registrado: ${money(b.optDouble("totalCost"))} USD\nUnidades: ${b.optInt("totalUnits")}\n\nDistribuciÃ³n:")
            val allocations = b.optJSONArray("allocations") ?: JSONArray()
            for (j in 0 until allocations.length()) {
                val a = allocations.optJSONObject(j) ?: continue
                details.append("\nâ¢ ${a.optString("productName")}: ${a.optInt("quantity")} unidades Â· ${money(a.optDouble("allocatedCost"))} USD Â· ${money(a.optDouble("unitCost"))} USD/unidad")
            }
            content.addView(note(details.toString()))
        }
        content.addView(button("Volver al inventario") { showInventory() })
    }


    private fun showCostHistory(productId: String) {
        if (!requireStoreManager()) return
        val products = readProducts()
        val product = (0 until products.length())
            .mapNotNull { products.optJSONObject(it) }
            .firstOrNull { it.optString("id") == productId } ?: run { showInventory(); return }
        baseScreen("Historial de costos", product.optString("name"))
        val history = product.optJSONArray("costHistory") ?: JSONArray()
        if (history.length() == 0) {
            content.addView(note("Este producto todavÃ­a no tiene cambios de costo registrados."))
        } else {
            for (i in history.length() - 1 downTo 0) {
                val item = history.optJSONObject(i) ?: continue
                content.addView(note(
                    "Fecha: ${formatDateTime(item.optLong("timestamp"))}\n" +
                    "Costo anterior: ${money(item.optDouble("oldCost"))} USD\n" +
                    "Costo nuevo: ${money(item.optDouble("newCost"))} USD\n" +
                    "Motivo: ${item.optString("reason")}\n" +
                    "Responsable: ${item.optString("username")}" 
                ))
            }
        }
        content.addView(button("Volver al inventario") { showInventory() })
    }

    private fun showStockAdjustment(productId: String) {
        if (!requireStoreManager()) return
        val products = readProducts()
        val index = (0 until products.length()).firstOrNull { products.optJSONObject(it)?.optString("id") == productId } ?: run { showInventory(); return }
        val p = products.optJSONObject(index) ?: run { showInventory(); return }
        baseScreen("Ajustar existencia", p.optString("name"))
        content.addView(note("Existencia actual: ${p.optInt("stock", 0)} unidades. Usa este ajuste para pÃ©rdidas, daÃ±os, conteos fÃ­sicos o correcciones justificadas."))
        val newQty = field("Nueva cantidad real", decimal = true).apply { setText(p.optInt("stock", 0).toString()) }
        val reason = field("Motivo obligatorio del ajuste")
        content.addView(label("Cantidad comprobada")); content.addView(newQty)
        content.addView(label("Motivo")); content.addView(reason)
        content.addView(button("Guardar ajuste") {
            val q = numberOrNull(newQty.text.toString())
            val why = reason.text.toString().trim()
            if (q == null || q < 0 || q % 1.0 != 0.0 || why.isBlank()) {
                toast("Introduce una cantidad entera vÃ¡lida y explica el motivo."); return@button
            }
            val old = p.optInt("stock", 0)
            val now = System.currentTimeMillis()
            p.put("stock", q.toInt()); p.put("updatedAt", now)
            val movements = p.optJSONArray("stockMovements") ?: JSONArray()
            movements.put(JSONObject().apply {
                put("type", "ADJUSTMENT"); put("oldQuantity", old)
                put("newQuantity", q.toInt()); put("difference", q.toInt() - old)
                put("reason", why); put("timestamp", now)
                put("createdBy", currentUser?.optString("username") ?: "")
            })
            p.put("stockMovements", movements)
            if (!saveProducts(products)) { toast("No se pudo guardar el ajuste."); return@button }
            logEvent(currentUser?.optString("username") ?: "", "AjustÃ³ existencia de ${p.optString("name")}: $old a ${q.toInt()}. Motivo: $why")
            toast("Ajuste guardado y registrado.")
            showInventory()
        })
        content.addView(button("Cancelar") { showInventory() })
    }

    private fun allProductCategories(): List<String> = categories + readCustomCategories()

    private fun readCustomCategories(): List<String> = try {
        val array = JSONArray(prefs.getString(CUSTOM_CATEGORIES_KEY, "[]"))
        (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
    } catch (_: Exception) { emptyList() }

    private fun showAddCategoryDialog() {
        if (!requireStoreManager()) return
        val input = field("Nombre de la nueva categorÃ­a")
        AlertDialog.Builder(this)
            .setTitle("CategorÃ­a personalizada")
            .setMessage("Ejemplos: Medias, SÃ¡banas, Abrigos.")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                val value = input.text.toString().trim()
                if (value.isBlank()) { toast("Escribe un nombre."); return@setPositiveButton }
                if (allProductCategories().any { it.equals(value, true) }) { toast("Esa categorÃ­a ya existe."); return@setPositiveButton }
                val values = JSONArray()
                readCustomCategories().forEach { values.put(it) }
                values.put(value)
                prefs.edit().putString(CUSTOM_CATEGORIES_KEY, values.toString()).apply()
                logEvent(currentUser?.optString("username") ?: "", "CreÃ³ categorÃ­a de producto: $value")
                toast("CategorÃ­a aÃ±adida. SelecciÃ³nala al registrar el producto.")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // --------------------------------------------------
    // INTERCAMBIO UNIFICADO CIFRADO - ETAPA 9, PARTE 7A
    // Un paquete por destinatario, con mÃ³dulos y campos filtrados por permisos.
    // La importaciÃ³n validada y transaccional corresponde a la Parte 7B.
    // --------------------------------------------------

    private var pendingTransferPassword: String = ""
    private var pendingTransferRecipientDeviceId: String = ""
    private var pendingTransferRecipientUsername: String = ""
    private var pendingTransferRecipientLabel: String = ""

    /** Punto Ãºnico de exportaciÃ³n. El destinatario determina la direcciÃ³n y los mÃ³dulos. */
    private fun showUnifiedTransferCenter() {
        val user = currentUser ?: run { showLogin(); return }
        baseScreen("Intercambio de datos", "Un paquete cifrado con todos los mÃ³dulos autorizados")
        content.addView(note("Prepara o importa un Ãºnico paquete cifrado. Antes de aplicar los datos, Lili Shop comprobarÃ¡ el remitente, destinatario, permisos, duplicados y conflictos. La aplicaciÃ³n requerirÃ¡ tu confirmaciÃ³n."))
        content.addView(button("Preparar archivos exportables paraâ¦") { chooseUnifiedTransferRecipient() })
        content.addView(button("Importar archivo recibido") { askUnifiedTransferImportPassword() })
        content.addView(note(if (user.optString("role") == ADMIN) {
            "Desde este telÃ©fono puedes enviar asignaciones, productos, precios de venta, permisos y descuentos autorizados a un telÃ©fono trabajador registrado."
        } else {
            "Desde este telÃ©fono puedes enviar tus ventas completadas y los movimientos de caja vinculados a esas ventas a la administradora. No se exportan costos ni datos financieros internos."
        }))
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun chooseUnifiedTransferRecipient() {
        val user = currentUser ?: return
        if (user.optString("role") == ADMIN) {
            val devices = readAuthorizedDevices()
            val active = mutableListOf<JSONObject>()
            for (i in 0 until devices.length()) {
                val item = devices.optJSONObject(i) ?: continue
                if (item.optBoolean("authorized", false)) active.add(item)
            }
            if (active.isEmpty()) {
                toast("No hay telÃ©fonos trabajadores autorizados. Registra primero el dispositivo.")
                return
            }
            val labels = active.map { "${it.optString("label", "TelÃ©fono trabajador")} Â· @${it.optString("username")}" }.toTypedArray()
            AlertDialog.Builder(this).setTitle("Seleccionar destinatario")
                .setItems(labels) { _, which ->
                    val device = active[which]
                    pendingTransferRecipientDeviceId = device.optString("deviceId")
                    pendingTransferRecipientUsername = device.optString("username")
                    pendingTransferRecipientLabel = device.optString("label", "TelÃ©fono trabajador")
                    askUnifiedTransferPassword()
                }.setNegativeButton("Cancelar", null).show()
        } else if (user.optString("role") == WORKER && hasPermission(user, SALES)) {
            // La cuenta administradora no tiene por quÃ© existir en el telÃ©fono trabajador.
            // El protocolo identifica el destino por rol; el telÃ©fono receptor valida su propia sesiÃ³n.
            pendingTransferRecipientDeviceId = ""
            pendingTransferRecipientUsername = "ADMIN"
            pendingTransferRecipientLabel = "Administradora"
            askUnifiedTransferPassword()
        } else {
            toast("Tu cuenta no tiene autorizaciÃ³n para preparar este intercambio.")
        }
    }

    private fun askUnifiedTransferPassword() {
        val user = currentUser ?: return
        val recipient = pendingTransferRecipientLabel.ifBlank { "destinatario" }
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "ContraseÃ±a de transferencia (mÃ­nimo 10 caracteres)"
        }
        AlertDialog.Builder(this)
            .setTitle("Preparar paquete para $recipient")
            .setMessage("Se crearÃ¡ un solo paquete cifrado con los mÃ³dulos autorizados. Comparte la contraseÃ±a por un canal diferente al archivo.")
            .setView(input)
            .setNegativeButton("Cancelar") { _, _ -> clearPendingTransfer() }
            .setPositiveButton("Continuar") { _, _ ->
                val password = input.text.toString()
                if (password.length < 10) {
                    toast("La contraseÃ±a debe tener al menos 10 caracteres.")
                    clearPendingTransfer()
                    return@setPositiveButton
                }
                pendingTransferPassword = password
                val direction = if (user.optString("role") == ADMIN) "admin-a-trabajador" else "trabajador-a-admin"
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_TITLE, "LiliShop-intercambio-$direction-${System.currentTimeMillis()}.lst")
                }
                startActivityForResult(intent, TRANSFER_EXPORT_REQUEST)
            }
            .show()
    }

    private fun clearPendingTransfer() {
        pendingTransferPassword = ""
        pendingTransferRecipientDeviceId = ""
        pendingTransferRecipientUsername = ""
        pendingTransferRecipientLabel = ""
    }

    private fun createUnifiedTransferPackage(password: String): ByteArray {
        val user = currentUser ?: throw IllegalStateException("SesiÃ³n cerrada")
        val isAdminSender = user.optString("role") == ADMIN
        val deviceId = getOrCreateDeviceId()
        val payloadData = JSONObject()
        val modules = JSONArray()
        if (isAdminSender) {
            require(pendingTransferRecipientDeviceId.isNotBlank()) { "Destinatario no vÃ¡lido." }
            val device = authorizedDeviceById(pendingTransferRecipientDeviceId)
                ?: throw IllegalStateException("El telÃ©fono destinatario ya no estÃ¡ autorizado.")
            require(device.optString("username").equals(pendingTransferRecipientUsername, true)) { "El destinatario no coincide con el registro autorizado." }
            val worker = (0 until readUsers().length()).mapNotNull { readUsers().optJSONObject(it) }
                .firstOrNull { it.optString("username").equals(pendingTransferRecipientUsername, true) && it.optString("role") == WORKER && it.optBoolean("active", true) }
                ?: throw IllegalStateException("La cuenta del trabajador no estÃ¡ activa.")
            val permissions = worker.optJSONArray("permissions") ?: JSONArray()
            val reservations = JSONArray()
            val reservedIds = mutableSetOf<String>()
            val allReservations = readInventoryReservations()
            for (i in 0 until allReservations.length()) {
                val reservation = allReservations.optJSONObject(i) ?: continue
                if (reservation.optString("deviceId") != pendingTransferRecipientDeviceId) continue
                val qty = reservation.optInt("quantity", 0).coerceAtLeast(0)
                if (qty <= 0) continue
                reservations.put(JSONObject().put("productId", reservation.optString("productId")).put("deviceId", pendingTransferRecipientDeviceId).put("quantity", qty))
                reservedIds.add(reservation.optString("productId"))
            }
            val safeProducts = JSONArray()
            val allProducts = readProducts()
            for (i in 0 until allProducts.length()) {
                val product = allProducts.optJSONObject(i) ?: continue
                val id = product.optString("id")
                if (!reservedIds.contains(id)) continue
                val quantity = quantityReservedForDevice(id, pendingTransferRecipientDeviceId)
                safeProducts.put(JSONObject().apply {
                    put("id", id); put("name", product.optString("name")); put("code", product.optString("code"))
                    put("category", product.optString("category")); put("price", product.optDouble("price", 0.0))
                    put("stock", quantity)
                    put("stockMovements", JSONArray())
                })
            }
            payloadData.put("products", safeProducts)
            payloadData.put("inventoryReservations", reservations)
            payloadData.put("workerPermissions", JSONArray(permissions.toString()))
            payloadData.put("workerCompensationHistory", JSONArray((worker.optJSONArray("compensationHistory") ?: JSONArray()).toString()))
            val workerCommissionPeriod = configuredPeriodAt(worker.optString("username"), WORKER, "COMMISSION", System.currentTimeMillis())
            val workerCommission = commissionAccrued(worker.optString("username"), WORKER, workerCommissionPeriod)
            val workerSettlements = readPayrollSettlements()
            var workerCommissionPaid = 0.0
            var workerCommissionAccrued = commissionNetAccrued(worker.optString("username"), WORKER, workerCommissionPeriod)
            var workerCarryApplied = 0.0
            for (settlementIndex in 0 until workerSettlements.length()) {
                val settlement = workerSettlements.optJSONObject(settlementIndex) ?: continue
                if (settlement.optString("username") == worker.optString("username") && settlement.optString("role") == WORKER && settlement.optString("type") == "COMMISSION" && settlement.optLong("periodStart") == workerCommissionPeriod.start && settlement.optLong("periodEnd") == workerCommissionPeriod.end) {
                    workerCommissionPaid = settlement.optDouble("paidAmount", 0.0)
                    workerCommissionAccrued = settlement.optDouble("accruedAmount", workerCommissionAccrued)
                    workerCarryApplied = settlement.optDouble("carryForwardApplied", 0.0)
                    break
                }
            }
            payloadData.put("workerCommissionSummary", JSONObject().apply {
                put("periodStart", workerCommissionPeriod.start); put("periodEnd", workerCommissionPeriod.end)
                put("periodLabel", workerCommissionPeriod.label); put("commissionEstimate", workerCommissionAccrued)
                put("grossCommissionEstimate", workerCommission.first)
                put("carryForwardAvailable", commissionCarryForward(worker.optString("username"), WORKER, workerCommissionPeriod))
                put("carryForwardApplied", workerCarryApplied)
                put("paidAmount", workerCommissionPaid); put("pendingAmount", (workerCommissionAccrued - workerCommissionPaid).coerceAtLeast(0.0))
                put("missingCostSales", workerCommission.second); put("calculatedAt", System.currentTimeMillis())
            })
            // Sincroniza Ãºnicamente estados de pago/anulaciÃ³n de ventas que nacieron en este telÃ©fono.
            val saleStatusUpdates = JSONArray()
            val adminSalesForWorker = readSales()
            for (i in 0 until adminSalesForWorker.length()) {
                val sale = adminSalesForWorker.optJSONObject(i) ?: continue
                if (sale.optString("deviceId") != pendingTransferRecipientDeviceId ||
                    !sale.optString("sellerUsername").equals(worker.optString("username"), true)) continue
                if (sale.optString("paymentStatus").isBlank() && sale.optString("status") !in setOf("VOIDED", "CANCELLED_PENDING_PAYMENT")) continue
                saleStatusUpdates.put(JSONObject().apply {
                    listOf("id", "status", "paymentStatus", "paymentReference", "paymentConfirmedAt", "paymentConfirmedBy",
                        "cancelledAt", "cancelledBy", "cancellationReason", "voidedAt", "voidedBy", "voidReason",
                        "refundStatus", "refundReference", "refundConfirmedAt", "refundConfirmedBy", "refundAmount", "refundMethod").forEach { key ->
                        if (sale.has(key)) put(key, sale.get(key))
                    }
                })
            }
            payloadData.put("saleStatusUpdates", saleStatusUpdates)
            if (saleStatusUpdates.length() > 0) modules.put("SALES_STATUS_UPDATES")
            payloadData.put("authorizedDevice", JSONObject().put("deviceId", device.optString("deviceId")).put("username", device.optString("username")).put("label", device.optString("label")).put("authorized", true))
            if (hasPermission(worker, DISCOUNTS)) {
                val safeDiscounts = JSONArray()
                val rules = readDiscountRules()
                for (i in 0 until rules.length()) {
                    val rule = rules.optJSONObject(i) ?: continue
                    if (!rule.optBoolean("enabled", false)) continue
                    safeDiscounts.put(JSONObject().apply {
                        listOf("id", "name", "type", "valueType", "value", "category", "productId", "productName", "minPurchase", "minQuantity", "activeFrom", "activeUntil", "enabled").forEach { key -> if (rule.has(key)) put(key, rule.get(key)) }
                        put("authorizedUsers", JSONArray().put(worker.optString("username")))
                    })
                }
                payloadData.put("discountRules", safeDiscounts)
                modules.put("DISCOUNTS")
            }
            if (hasPermission(worker, INVENTORY)) modules.put("INVENTORY")
            if (hasPermission(worker, PRICE)) modules.put("PRICE")
            if (hasPermission(worker, SALES)) modules.put("SALES_CONFIGURATION")
            modules.put("DEVICE_AUTHORIZATION")
            modules.put("INVENTORY_RESERVATIONS")
            val customCategories = prefs.getString(CUSTOM_CATEGORIES_KEY, "[]") ?: "[]"
            payloadData.put("customCategories", customCategories)
            payloadData.put("moduleList", JSONArray(modules.toString()))
        } else {
            require(user.optString("role") == WORKER && hasPermission(user, SALES)) { "No tienes permiso para exportar ventas." }
            val sales = JSONArray()
            val saleIds = mutableSetOf<String>()
            val sourceSales = readSales()
            for (i in 0 until sourceSales.length()) {
                val sale = sourceSales.optJSONObject(i) ?: continue
                val saleDevice = sale.optString("deviceId")
                val legacyLocal = saleDevice.isBlank() && sale.optString("sellerUsername").equals(user.optString("username"), true)
                if (saleDevice != deviceId && !legacyLocal) continue
                if (sale.optString("status", "COMPLETED") != "COMPLETED") continue
                val safeItems = JSONArray()
                val items = sale.optJSONArray("items") ?: JSONArray()
                for (j in 0 until items.length()) {
                    val item = items.optJSONObject(j) ?: continue
                    safeItems.put(JSONObject().apply {
                        listOf("productId", "name", "code", "quantity", "unitPrice", "lineSubtotal", "discountAmount", "lineTotal").forEach { key -> if (item.has(key)) put(key, item.get(key)) }
                    })
                }
                if (safeItems.length() == 0) continue
                val id = sale.optString("id")
                if (id.isBlank()) continue
                saleIds.add(id)
                sales.put(JSONObject().apply {
                    listOf("id", "timestamp", "sellerUsername", "sellerName", "subtotal", "discountAmount", "total", "currency", "paymentMethod", "paymentStatus", "paymentReference", "paymentConfirmedAt", "paymentConfirmedBy", "discountId", "discountName").forEach { key -> if (sale.has(key)) put(key, sale.get(key)) }
                    put("items", safeItems); put("status", sale.optString("status", "COMPLETED")); put("sourceDeviceId", deviceId)
                })
            }
            require(sales.length() > 0) { "No hay ventas completadas de este telÃ©fono para preparar." }
            val cashMovements = JSONArray()
            val movements = readCashMovements()
            for (i in 0 until movements.length()) {
                val movement = movements.optJSONObject(i) ?: continue
                if (movement.optString("type") != "SALE" || !saleIds.contains(movement.optString("saleId"))) continue
                cashMovements.put(JSONObject().apply {
                    listOf("id", "sessionId", "type", "amount", "note", "saleId", "timestamp", "username").forEach { key -> if (movement.has(key)) put(key, movement.get(key)) }
                    put("sourceDeviceId", deviceId)
                })
            }
            payloadData.put("sales", sales)
            payloadData.put("cashMovements", cashMovements)
            payloadData.put("soldQuantities", JSONObject(readDeviceSoldQuantities().toString()))
            modules.put("SALES")
            if (cashMovements.length() > 0) modules.put("CASH_SALE_MOVEMENTS")
            modules.put("INVENTORY_SOLD_QUANTITIES")
            payloadData.put("moduleList", JSONArray(modules.toString()))
        }
        val payload = JSONObject().apply {
            put("format", "LiliShopUnifiedTransfer")
            put("version", 2)
            put("protocol", "LILI_UNIFIED_2")
            put("packageId", UUID.randomUUID().toString())
            put("createdAt", System.currentTimeMillis())
            put("direction", if (isAdminSender) "ADMIN_TO_WORKER" else "WORKER_TO_ADMIN")
            put("senderDeviceId", deviceId)
            put("senderUsername", user.optString("username"))
            put("senderRole", user.optString("role"))
            put("recipientDeviceId", pendingTransferRecipientDeviceId)
            put("recipientUsername", pendingTransferRecipientUsername)
            put("recipientRole", if (isAdminSender) WORKER else ADMIN)
            put("recipientLabel", pendingTransferRecipientLabel)
            put("modules", modules)
            put("data", payloadData)
        }.toString().toByteArray(Charsets.UTF_8)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(deriveBackupKey(password, salt), "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(TRANSFER_MAGIC)
        return TRANSFER_MAGIC + salt + iv + cipher.doFinal(payload)
    }


    private var pendingTransferImportPassword: String = ""

    private fun askUnifiedTransferImportPassword() {
        val user = currentUser ?: return
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "ContraseÃ±a del paquete (mÃ­nimo 10 caracteres)"
        }
        AlertDialog.Builder(this)
            .setTitle("Importar paquete recibido")
            .setMessage("Selecciona el archivo cifrado. La contraseÃ±a debe haberse compartido por otro canal.")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Seleccionar archivo") { _, _ ->
                val password = input.text.toString()
                if (password.length < 10) {
                    toast("La contraseÃ±a debe tener al menos 10 caracteres.")
                    return@setPositiveButton
                }
                pendingTransferImportPassword = password
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/octet-stream"
                }
                startActivityForResult(intent, TRANSFER_IMPORT_REQUEST)
            }
            .show()
    }

    private data class TransferImportPlan(
        val payload: JSONObject,
        val newSales: JSONArray,
        val newCashMovements: JSONArray,
        val productsAfter: JSONArray,
        val reservationsAfter: JSONArray,
        val soldQuantitiesAfter: JSONObject,
        val authorizedDevicesAfter: JSONArray,
        val usersAfter: JSONArray,
        val discountsAfter: JSONArray,
        val categoriesAfter: JSONArray,
        val pendingCashAfter: JSONArray,
        val importedPackagesAfter: JSONArray,
        val direction: String,
        val summary: String
    )

    private fun decryptUnifiedTransferPackage(bytes: ByteArray, password: String): JSONObject {
        val headerSize = TRANSFER_MAGIC.size + 16 + 12
        require(bytes.size > headerSize + 16) { "El archivo estÃ¡ incompleto o daÃ±ado." }
        require(bytes.copyOfRange(0, TRANSFER_MAGIC.size).contentEquals(TRANSFER_MAGIC)) {
            "El archivo no es un paquete de intercambio Lili Shop."
        }
        val saltStart = TRANSFER_MAGIC.size
        val salt = bytes.copyOfRange(saltStart, saltStart + 16)
        val ivStart = saltStart + 16
        val iv = bytes.copyOfRange(ivStart, ivStart + 12)
        val encrypted = bytes.copyOfRange(headerSize, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(deriveBackupKey(password, salt), "AES"),
            GCMParameterSpec(128, iv)
        )
        cipher.updateAAD(TRANSFER_MAGIC)
        return JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
    }

    private fun historicalProductCost(product: JSONObject, saleTimestamp: Long): Double? {
        val history = product.optJSONArray("costHistory") ?: return null
        var bestTimestamp = Long.MIN_VALUE
        var bestCost: Double? = null
        for (i in 0 until history.length()) {
            val entry = history.optJSONObject(i) ?: continue
            val timestamp = entry.optLong("timestamp", 0L)
            if (timestamp <= saleTimestamp && timestamp >= bestTimestamp && entry.has("newCost")) {
                bestTimestamp = timestamp
                bestCost = entry.optDouble("newCost", 0.0).takeIf { it.isFinite() && it >= 0.0 }
            }
        }
        return bestCost
    }

    private fun prepareUnifiedTransferImport(payload: JSONObject): TransferImportPlan {
        val user = currentUser ?: throw IllegalStateException("La sesiÃ³n estÃ¡ cerrada.")
        require(payload.optString("format") == "LiliShopUnifiedTransfer") { "Formato de paquete desconocido." }
        require(payload.optInt("version") == 2 && payload.optString("protocol") == "LILI_UNIFIED_2") {
            "La versiÃ³n del paquete no es compatible con esta aplicaciÃ³n."
        }
        val packageId = payload.optString("packageId")
        require(packageId.isNotBlank() && run {
            try { UUID.fromString(packageId); true } catch (_: Exception) { false }
        }) { "El identificador del paquete no es vÃ¡lido." }

        val imported = JSONArray(prefs.getString(TRANSFER_IMPORTED_PACKAGES_KEY, "[]") ?: "[]")
        for (i in 0 until imported.length()) {
            if (imported.optString(i) == packageId) {
                throw IllegalStateException("Este paquete ya fue importado. No se aplicaron cambios.")
            }
        }

        val direction = payload.optString("direction")
        val senderRole = payload.optString("senderRole")
        val senderDeviceId = payload.optString("senderDeviceId")
        val senderUsername = payload.optString("senderUsername")
        val recipientDeviceId = payload.optString("recipientDeviceId")
        val recipientUsername = payload.optString("recipientUsername")
        val data = payload.optJSONObject("data") ?: throw IllegalArgumentException("El paquete no contiene datos.")
        val newSales = JSONArray()
        val newCashMovements = JSONArray()
        val productsAfter = JSONArray(readProducts().toString())
        val reservationsAfter = JSONArray(readInventoryReservations().toString())
        val soldAfter = JSONObject(readDeviceSoldQuantities().toString())
        val devicesAfter = JSONArray(readAuthorizedDevices().toString())
        val usersAfter = JSONArray(readUsers().toString())
        val discountsAfter = JSONArray(readDiscountRules().toString())
        val categoriesAfter = JSONArray(prefs.getString(CUSTOM_CATEGORIES_KEY, "[]") ?: "[]")
        val pendingCashAfter = JSONArray(prefs.getString(TRANSFER_PENDING_CASH_KEY, "[]") ?: "[]")
        val importedAfter = JSONArray(imported.toString())

        if (direction == "WORKER_TO_ADMIN") {
            require(user.optString("role") == ADMIN && senderRole == WORKER &&
                payload.optString("recipientRole") == ADMIN && recipientUsername.equals("ADMIN", true)) {
                "Este paquete no estÃ¡ dirigido a una cuenta administradora."
            }
            val device = (0 until devicesAfter.length()).mapNotNull { devicesAfter.optJSONObject(it) }
                .firstOrNull { it.optString("deviceId") == senderDeviceId && it.optBoolean("authorized", false) }
                ?: throw IllegalArgumentException("El telÃ©fono remitente no estÃ¡ autorizado en este registro.")
            require(device.optString("username").equals(senderUsername, true)) {
                "El usuario del remitente no coincide con el telÃ©fono autorizado."
            }

            val knownSaleIds = mutableSetOf<String>()
            for (i in 0 until readSales().length()) {
                readSales().optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() }?.let { knownSaleIds.add(it) }
            }
            val sourceSales = data.optJSONArray("sales") ?: throw IllegalArgumentException("Falta el mÃ³dulo de ventas.")
            val requiredByProduct = mutableMapOf<String, Int>()
            val validNewSales = JSONArray()
            for (i in 0 until sourceSales.length()) {
                val sale = sourceSales.optJSONObject(i) ?: throw IllegalArgumentException("Hay una venta con formato incorrecto.")
                val saleId = sale.optString("id")
                require(saleId.isNotBlank() && sale.optString("status", "COMPLETED") == "COMPLETED" &&
                    sale.optString("sellerUsername").equals(senderUsername, true)) {
                    "El paquete contiene una venta sin identificador, no completada o atribuida a otro usuario."
                }
                if (knownSaleIds.contains(saleId)) continue
                val items = sale.optJSONArray("items") ?: throw IllegalArgumentException("Una venta no contiene sus artÃ­culos.")
                require(items.length() > 0) { "Una venta no contiene artÃ­culos." }
                for (j in 0 until items.length()) {
                    val item = items.optJSONObject(j) ?: throw IllegalArgumentException("Un artÃ­culo de venta estÃ¡ daÃ±ado.")
                    val productId = item.optString("productId")
                    val quantity = item.optInt("quantity", 0)
                    require(productId.isNotBlank() && quantity > 0) { "Una venta contiene un producto o cantidad no vÃ¡lidos." }
                    requiredByProduct[productId] = (requiredByProduct[productId] ?: 0) + quantity
                }
                validNewSales.put(JSONObject(sale.toString()).put("deviceId", senderDeviceId))
                knownSaleIds.add(saleId)
            }

            // Validar todas las reservas antes de modificar existencias: no se aceptan ventas por encima de lo asignado.
            for ((productId, quantity) in requiredByProduct) {
                val productIndex = findProductIndex(productsAfter, productId)
                require(productIndex >= 0) { "No existe en la administradora el producto $productId. No se aplicÃ³ ningÃºn dato." }
                val reserved = quantityReservedForDevice(productId, senderDeviceId)
                require(quantity <= reserved) {
                    "Conflicto de inventario: el telÃ©fono tenÃ­a $reserved unidades reservadas de $productId y el paquete informa $quantity vendidas."
                }
            }

            val adminSales = readSales()
            for (i in 0 until validNewSales.length()) {
                val sale = validNewSales.getJSONObject(i)
                val saleId = sale.optString("id")
                val items = sale.getJSONArray("items")
                for (j in 0 until items.length()) {
                    val item = items.getJSONObject(j)
                    val productId = item.optString("productId")
                    val quantity = item.optInt("quantity")
                    val ix = findProductIndex(productsAfter, productId)
                    val product = productsAfter.getJSONObject(ix)
                    val historicalCost = historicalProductCost(product, sale.optLong("timestamp", payload.optLong("createdAt")))
                    if (historicalCost != null) {
                        item.put("unitCost", historicalCost)
                        item.put("lineCost", historicalCost * quantity)
                    }
                    product.put("stock", (product.optInt("stock", 0) - quantity).coerceAtLeast(0))
                    val stockMovements = product.optJSONArray("stockMovements") ?: JSONArray()
                    stockMovements.put(JSONObject().apply {
                        put("type", "SALE"); put("saleId", saleId); put("quantity", -quantity)
                        put("timestamp", sale.optLong("timestamp", payload.optLong("createdAt")))
                        put("username", sale.optString("sellerUsername"))
                        put("sourceDeviceId", senderDeviceId)
                    })
                    product.put("stockMovements", stockMovements)
                    for (r in 0 until reservationsAfter.length()) {
                        val reservation = reservationsAfter.optJSONObject(r) ?: continue
                        if (reservation.optString("productId") == productId && reservation.optString("deviceId") == senderDeviceId) {
                            reservation.put("quantity", (reservation.optInt("quantity") - quantity).coerceAtLeast(0))
                            break
                        }
                    }
                }
                adminSales.put(sale)
                newSales.put(sale)
            }

            val sourceCash = data.optJSONArray("cashMovements") ?: JSONArray()
            val existingCashIds = mutableSetOf<String>()
            for (i in 0 until pendingCashAfter.length()) {
                pendingCashAfter.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() }?.let { existingCashIds.add(it) }
            }
            for (i in 0 until sourceCash.length()) {
                val movement = sourceCash.optJSONObject(i) ?: continue
                val movementId = movement.optString("id")
                if (movementId.isBlank() || existingCashIds.contains(movementId)) continue
                val saleId = movement.optString("saleId")
                if (!knownSaleIds.contains(saleId)) continue
                pendingCashAfter.put(JSONObject(movement.toString()).apply {
                    put("sourceDeviceId", senderDeviceId)
                    put("sourceUsername", senderUsername)
                    put("receivedAt", System.currentTimeMillis())
                    put("reconciliationStatus", "PENDING")
                })
                existingCashIds.add(movementId)
                newCashMovements.put(movement)
            }
            // El registro de caja de origen se conserva como referencia; nunca se suma a una caja local abierta.
            val duplicateCount = (sourceSales.length() - newSales.length()).coerceAtLeast(0)
            val summary = "Ventas nuevas: ${newSales.length()}\nVentas ya registradas (no duplicadas): $duplicateCount\nMovimientos de efectivo pendientes de conciliaciÃ³n: ${newCashMovements.length()}\nProductos afectados: ${requiredByProduct.size}"
            importedAfter.put(packageId)
            return TransferImportPlan(
                payload, newSales, newCashMovements, productsAfter, reservationsAfter, soldAfter,
                devicesAfter, usersAfter, discountsAfter, categoriesAfter, pendingCashAfter,
                importedAfter, direction, summary
            )
        }

        if (direction == "ADMIN_TO_WORKER") {
            require(user.optString("role") == WORKER && senderRole == ADMIN &&
                payload.optString("recipientRole") == WORKER) {
                "Este paquete estÃ¡ destinado a un telÃ©fono trabajador."
            }
            require(recipientDeviceId == getOrCreateDeviceId() &&
                recipientUsername.equals(user.optString("username"), true)) {
                "El paquete fue preparado para otro telÃ©fono o usuario."
            }
            require(senderUsername.isNotBlank() && senderDeviceId.isNotBlank()) {
                "No se pudo identificar a la administradora remitente."
            }

            val authorized = data.optJSONObject("authorizedDevice")
                ?: throw IllegalArgumentException("Falta la autorizaciÃ³n de este telÃ©fono.")
            require(authorized.optString("deviceId") == getOrCreateDeviceId() &&
                authorized.optString("username").equals(user.optString("username"), true) &&
                authorized.optBoolean("authorized", false)) {
                "La autorizaciÃ³n incluida no corresponde a esta cuenta y telÃ©fono."
            }

            val incomingProducts = data.optJSONArray("products") ?: JSONArray()
            val reservations = data.optJSONArray("inventoryReservations") ?: JSONArray()
            val sold = readDeviceSoldQuantities()
            val salesAfterSync = readSales()
            val incomingSaleUpdates = data.optJSONArray("saleStatusUpdates") ?: JSONArray()
            for (u in 0 until incomingSaleUpdates.length()) {
                val update = incomingSaleUpdates.optJSONObject(u) ?: continue
                val saleId = update.optString("id")
                if (saleId.isBlank()) continue
                val saleIndex = (0 until salesAfterSync.length()).firstOrNull { salesAfterSync.optJSONObject(it)?.optString("id") == saleId } ?: continue
                val localSale = salesAfterSync.optJSONObject(saleIndex) ?: continue
                val oldStatus = localSale.optString("status")
                val newStatus = update.optString("status", oldStatus)
                val releasesStock = newStatus in setOf("VOIDED", "CANCELLED_PENDING_PAYMENT") && oldStatus !in setOf("VOIDED", "CANCELLED_PENDING_PAYMENT")
                if (releasesStock) {
                    val saleItems = localSale.optJSONArray("items") ?: JSONArray()
                    for (j in 0 until saleItems.length()) {
                        val item = saleItems.optJSONObject(j) ?: continue
                        val productId = item.optString("productId")
                        val qty = item.optInt("quantity", 0).coerceAtLeast(0)
                        sold.put(productId, (sold.optInt(productId, 0) - qty).coerceAtLeast(0))
                    }
                }
                listOf("status", "paymentStatus", "paymentReference", "paymentConfirmedAt", "paymentConfirmedBy",
                    "cancelledAt", "cancelledBy", "cancellationReason", "voidedAt", "voidedBy", "voidReason",
                    "refundStatus", "refundReference", "refundConfirmedAt", "refundConfirmedBy", "refundAmount", "refundMethod").forEach { key ->
                    if (update.has(key)) localSale.put(key, update.get(key))
                }
            }
            if (incomingSaleUpdates.length() > 0) data.put("salesAfterSync", salesAfterSync)
            for (i in 0 until incomingProducts.length()) {
                val incoming = incomingProducts.optJSONObject(i) ?: throw IllegalArgumentException("Un producto recibido estÃ¡ daÃ±ado.")
                val id = incoming.optString("id")
                require(id.isNotBlank() && incoming.optInt("stock", -1) >= 0) { "Un producto recibido tiene datos invÃ¡lidos." }
                val assigned = (0 until reservations.length()).mapNotNull { reservations.optJSONObject(it) }
                    .filter { it.optString("productId") == id && it.optString("deviceId") == getOrCreateDeviceId() }
                    .sumOf { it.optInt("quantity", 0).coerceAtLeast(0) }
                require(assigned > 0 && assigned == incoming.optInt("stock")) {
                    "La cantidad asignada para ${incoming.optString("name")} no coincide con la reserva del paquete."
                }
                val existingIndex = findProductIndex(productsAfter, id)
                val existing = if (existingIndex >= 0) productsAfter.optJSONObject(existingIndex) else null
                val remaining = (assigned - sold.optInt(id, 0).coerceAtLeast(0)).coerceAtLeast(0)
                val merged = if (existing == null) JSONObject() else JSONObject(existing.toString())
                listOf("id", "name", "code", "category", "price").forEach { key ->
                    if (incoming.has(key)) merged.put(key, incoming.get(key))
                }
                // No se importan ni se sustituyen costo, lotes, mÃ¡rgenes u otros datos internos.
                merged.put("stock", remaining)
                if (!merged.has("stockMovements")) merged.put("stockMovements", JSONArray())
                merged.put("updatedAt", payload.optLong("createdAt"))
                if (existingIndex >= 0) productsAfter.put(existingIndex, merged) else productsAfter.put(merged)
            }

            val deviceId = getOrCreateDeviceId()
            // Reemplazar el conjunto completo de reservas de este telÃ©fono evita conservar asignaciones revocadas.
            for (i in reservationsAfter.length() - 1 downTo 0) {
                if (reservationsAfter.optJSONObject(i)?.optString("deviceId") == deviceId) {
                    reservationsAfter.remove(i)
                }
            }
            for (i in 0 until reservations.length()) {
                val reservation = reservations.optJSONObject(i) ?: continue
                require(reservation.optString("deviceId") == deviceId && reservation.optInt("quantity", 0) > 0) {
                    "El paquete incluye una reserva para otro telÃ©fono o una cantidad invÃ¡lida."
                }
                var replaced = false
                for (j in 0 until reservationsAfter.length()) {
                    val old = reservationsAfter.optJSONObject(j) ?: continue
                    if (old.optString("productId") == reservation.optString("productId") && old.optString("deviceId") == deviceId) {
                        reservationsAfter.put(j, JSONObject(reservation.toString())); replaced = true; break
                    }
                }
                if (!replaced) reservationsAfter.put(JSONObject(reservation.toString()))
            }

            var deviceReplaced = false
            for (i in 0 until devicesAfter.length()) {
                val old = devicesAfter.optJSONObject(i) ?: continue
                if (old.optString("deviceId") == deviceId) {
                    devicesAfter.put(i, JSONObject(authorized.toString())); deviceReplaced = true; break
                }
            }
            if (!deviceReplaced) devicesAfter.put(JSONObject(authorized.toString()))

            val rawPermissions = data.optJSONArray("workerPermissions")
                ?: throw IllegalArgumentException("Faltan los permisos asignados por la administradora.")
            val allowedWorkerPermissions = workerPermissionModules.map { it.first }.toSet()
            val permissions = JSONArray()
            for (i in 0 until rawPermissions.length()) {
                val permission = rawPermissions.optString(i)
                if (allowedWorkerPermissions.contains(permission) && (0 until permissions.length()).none { permissions.optString(it) == permission }) {
                    permissions.put(permission)
                }
            }
            for (i in 0 until usersAfter.length()) {
                val worker = usersAfter.optJSONObject(i) ?: continue
                if (worker.optString("username").equals(user.optString("username"), true)) {
                    worker.put("permissions", JSONArray(permissions.toString()))
                    val incomingCompensation = data.optJSONArray("workerCompensationHistory")
                    if (incomingCompensation != null) worker.put("compensationHistory", JSONArray(incomingCompensation.toString()))
                    val incomingCommissionSummary = data.optJSONObject("workerCommissionSummary")
                    if (incomingCommissionSummary != null) worker.put("commissionSummary", JSONObject(incomingCommissionSummary.toString()))
                    break
                }
            }

            val incomingDiscounts = data.optJSONArray("discountRules") ?: JSONArray()
            for (i in 0 until incomingDiscounts.length()) {
                val incoming = incomingDiscounts.optJSONObject(i) ?: continue
                val id = incoming.optString("id")
                if (id.isBlank()) continue
                val ix = (0 until discountsAfter.length()).firstOrNull { discountsAfter.optJSONObject(it)?.optString("id") == id }
                if (ix == null) discountsAfter.put(JSONObject(incoming.toString()))
                else discountsAfter.put(ix, JSONObject(incoming.toString()))
            }
            val incomingCategories = data.optString("customCategories", "[]")
            val parsedCategories = try { JSONArray(incomingCategories) } catch (_: Exception) { JSONArray() }
            val categorySet = mutableSetOf<String>()
            for (i in 0 until categoriesAfter.length()) categorySet.add(categoriesAfter.optString(i))
            for (i in 0 until parsedCategories.length()) {
                val category = parsedCategories.optString(i).trim()
                if (category.isNotBlank() && categorySet.add(category)) categoriesAfter.put(category)
            }
            importedAfter.put(packageId)
            val summary = "Productos recibidos: ${incomingProducts.length()}\nReservas actualizadas: ${reservations.length()}\nPermisos del trabajador actualizados.\nCondiciones de remuneraciÃ³n y resumen de comisiÃ³n personal actualizados.\nDescuentos recibidos: ${incomingDiscounts.length()}"
            return TransferImportPlan(
                payload, newSales, newCashMovements, productsAfter, reservationsAfter, sold,
                devicesAfter, usersAfter, discountsAfter, categoriesAfter, pendingCashAfter,
                importedAfter, direction, summary
            )
        }

        throw IllegalArgumentException("La direcciÃ³n del paquete no es vÃ¡lida.")
    }

    private fun applyUnifiedTransferImport(plan: TransferImportPlan) {
        val editor = prefs.edit()
            .putString(PRODUCTS_KEY, plan.productsAfter.toString())
            .putString(INVENTORY_RESERVATIONS_KEY, plan.reservationsAfter.toString())
            .putString(DEVICE_SOLD_QUANTITIES_KEY, plan.soldQuantitiesAfter.toString())
            .putString(AUTHORIZED_DEVICES_KEY, plan.authorizedDevicesAfter.toString())
            .putString(USERS_KEY, plan.usersAfter.toString())
            .putString(DISCOUNT_RULES_KEY, plan.discountsAfter.toString())
            .putString(CUSTOM_CATEGORIES_KEY, plan.categoriesAfter.toString())
            .putString(TRANSFER_PENDING_CASH_KEY, plan.pendingCashAfter.toString())
            .putString(TRANSFER_IMPORTED_PACKAGES_KEY, plan.importedPackagesAfter.toString())

        if (plan.direction == "ADMIN_TO_WORKER") {
            val syncedSales = plan.payload.optJSONObject("data")?.optJSONArray("salesAfterSync")
            if (syncedSales != null) editor.putString(SALES_KEY, syncedSales.toString())
        }

        if (plan.direction == "WORKER_TO_ADMIN") {
            val mergedSales = readSales()
            val incomingIds = mutableSetOf<String>()
            for (i in 0 until mergedSales.length()) mergedSales.optJSONObject(i)?.optString("id")?.let { incomingIds.add(it) }
            for (i in 0 until plan.newSales.length()) {
                val sale = plan.newSales.getJSONObject(i)
                if (!incomingIds.contains(sale.optString("id"))) mergedSales.put(sale)
            }
            editor.putString(SALES_KEY, mergedSales.toString())
        }

        val saved = editor.commit()
        require(saved) { "No se pudo guardar la importaciÃ³n. No se confirmÃ³ la operaciÃ³n." }
        if (plan.direction == "ADMIN_TO_WORKER") {
            val username = currentUser?.optString("username").orEmpty()
            val updatedUser = (0 until plan.usersAfter.length()).mapNotNull { plan.usersAfter.optJSONObject(it) }
                .firstOrNull { it.optString("username").equals(username, true) }
            if (updatedUser != null) currentUser?.put("permissions", JSONArray(updatedUser.optJSONArray("permissions")?.toString() ?: "[]"))
        }
        logEvent(currentUser?.optString("username") ?: "", "ImportÃ³ paquete ${plan.payload.optString("packageId")} (${plan.direction}); ventas nuevas ${plan.newSales.length()}; cobros pendientes ${plan.newCashMovements.length()}")
        toast("Intercambio aplicado correctamente.")
        if (plan.direction == "WORKER_TO_ADMIN") {
            AlertDialog.Builder(this).setTitle("Cobros pendientes de conciliaciÃ³n")
                .setMessage("Las ventas se incorporaron al registro y las existencias se actualizaron. Los movimientos de efectivo recibidos quedaron pendientes; no se sumaron a ninguna caja abierta.")
                .setPositiveButton("Aceptar") { _, _ -> showUnifiedTransferCenter() }.show()
        } else {
            showUnifiedTransferCenter()
        }
    }

    private fun shareTransferFile(uri: Uri) {
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(contentResolver, "Paquete de intercambio Lili Shop", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Enviar paquete de Lili Shop"))
        } catch (_: Exception) {
            toast("El paquete se guardÃ³. Puedes adjuntarlo manualmente desde WhatsApp o el correo.")
        }
    }

    // --------------------------------------------------
    // COPIAS DE SEGURIDAD CIFRADAS Y RECUPERACIÃN
    // --------------------------------------------------

    private fun showBackupManagement() {
        if (!requireAdmin()) return
        baseScreen("Copias de seguridad", "Respaldo cifrado de los datos guardados en este telÃ©fono")
        content.addView(note("El respaldo incluye los datos locales de Lili Shop: usuarios, inventario, lotes, ventas, caja, promociones, finanzas y registro de actividad. Se cifra con una contraseÃ±a que solo tÃº debes conservar."))
        content.addView(button("Crear copia cifrada") { askBackupPassword(false) })
        content.addView(button("Restaurar copia cifrada") { askBackupPassword(true) })
        content.addView(note("Guarda una copia fuera del telÃ©fono administrador. Si olvidas la contraseÃ±a de cifrado, no serÃ¡ posible recuperar el contenido."))
        content.addView(button("Volver al menÃº") { showHome() })
    }

    private fun askBackupPassword(restore: Boolean) {
        if (!requireAdmin()) return
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "ContraseÃ±a de respaldo (mÃ­nimo 10 caracteres)"
        }
        AlertDialog.Builder(this)
            .setTitle(if (restore) "ContraseÃ±a de la copia" else "Proteger la copia")
            .setMessage("Usa una contraseÃ±a fuerte y guÃ¡rdala en un lugar seguro. No es la contraseÃ±a de inicio de sesiÃ³n.")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Continuar") { _, _ ->
                val password = input.text.toString()
                if (password.length < 10) {
                    toast("La contraseÃ±a debe tener al menos 10 caracteres.")
                } else if (restore) {
                    pendingBackupPassword = password
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/octet-stream"
                    }
                    startActivityForResult(intent, BACKUP_RESTORE_REQUEST)
                } else {
                    pendingBackupPassword = password
                    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/octet-stream"
                        putExtra(Intent.EXTRA_TITLE, "LiliShop-respaldo-cifrado.lsb")
                    }
                    startActivityForResult(intent, BACKUP_CREATE_REQUEST)
                }
            }
            .show()
    }

    private var pendingBackupPassword: String = ""

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) {
            pendingBackupPassword = ""
            pendingTransferImportPassword = ""
            clearPendingTransfer()
            return
        }
        if (requestCode == TRANSFER_IMPORT_REQUEST) {
            val user = currentUser
            val password = pendingTransferImportPassword
            pendingTransferImportPassword = ""
            if (user == null || password.isBlank()) {
                toast("La sesiÃ³n o la contraseÃ±a de importaciÃ³n ya no estÃ¡ disponible.")
                return
            }
            try {
                val bytes = contentResolver.openInputStream(data.data!!)?.use { it.readBytes() }
                    ?: throw IllegalStateException("No se pudo leer el archivo seleccionado.")
                val payload = decryptUnifiedTransferPackage(bytes, password)
                val plan = prepareUnifiedTransferImport(payload)
                AlertDialog.Builder(this)
                    .setTitle("Revisar importaciÃ³n")
                    .setMessage("${plan.summary}\n\nRemitente: ${payload.optString("senderUsername")}\nDirecciÃ³n: ${plan.direction}\nFecha del paquete: ${formatDateTime(payload.optLong("createdAt"))}\n\nNo se aplicarÃ¡ ningÃºn cambio hasta que confirmes.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Confirmar e importar") { _, _ ->
                        try {
                            applyUnifiedTransferImport(plan)
                        } catch (e: Exception) {
                            toast(e.message ?: "No se pudo aplicar el paquete.")
                        }
                    }
                    .show()
            } catch (e: Exception) {
                toast(e.message ?: "No se pudo validar el paquete. No se aplicaron cambios.")
            }
            return
        }
        if (requestCode == TRANSFER_EXPORT_REQUEST) {
            val user = currentUser
            if (user == null || pendingTransferPassword.isBlank()) {
                clearPendingTransfer()
                toast("La sesiÃ³n o la preparaciÃ³n del paquete ya no estÃ¡ disponible.")
                return
            }
            val uri = data.data!!
            val password = pendingTransferPassword
            try {
                val bytes = createUnifiedTransferPackage(password)
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: throw IllegalStateException("No se pudo guardar el paquete.")
                logEvent(user.optString("username"), "PreparÃ³ paquete cifrado unificado para ${pendingTransferRecipientLabel}")
                toast("Paquete cifrado creado. Puedes enviarlo al destinatario seleccionado.")
                clearPendingTransfer()
                shareTransferFile(uri)
                showHome()
            } catch (e: Exception) {
                clearPendingTransfer()
                toast(e.message ?: "No se pudo preparar el paquete de intercambio.")
            }
            return
        }
        if (!requireAdmin()) {
            pendingBackupPassword = ""
            return
        }
        val uri = data.data!!
        val password = pendingBackupPassword
        pendingBackupPassword = ""
        try {
            when (requestCode) {
                BACKUP_CREATE_REQUEST -> {
                    val bytes = createEncryptedBackup(password)
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: throw IllegalStateException("No se pudo abrir el destino de la copia.")
                    logEvent(currentUser?.optString("username") ?: "", "CreÃ³ una copia de seguridad cifrada")
                    toast("Copia cifrada creada correctamente. GuÃ¡rdala fuera del telÃ©fono.")
                    showBackupManagement()
                }
                BACKUP_RESTORE_REQUEST -> {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("No se pudo leer el archivo seleccionado.")
                    AlertDialog.Builder(this)
                        .setTitle("Confirmar restauraciÃ³n")
                        .setMessage("La restauraciÃ³n reemplazarÃ¡ los datos locales actuales por los de la copia. Haz primero una copia del estado actual. Â¿Deseas continuar?")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Restaurar") { _, _ ->
                            try {
                                restoreEncryptedBackup(bytes, password)
                                logEvent(currentUser?.optString("username") ?: "", "RestaurÃ³ una copia de seguridad cifrada")
                                toast("Datos restaurados. La aplicaciÃ³n volverÃ¡ a la pantalla de acceso.")
                                currentUser = null
                                showLogin()
                            } catch (e: Exception) {
                                toast("No se pudo restaurar: contraseÃ±a incorrecta o archivo daÃ±ado.")
                            }
                        }
                        .show()
                }
            }
        } catch (e: Exception) {
            toast("No se pudo completar la operaciÃ³n de respaldo.")
        }
    }

    private fun deriveBackupKey(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, 220_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun createEncryptedBackup(password: String): ByteArray {
        val snapshot = JSONObject()
        for ((key, value) in prefs.all) {
            val entry = JSONObject()
            when (value) {
                is String -> entry.put("type", "string").put("value", value)
                is Boolean -> entry.put("type", "boolean").put("value", value)
                is Int -> entry.put("type", "int").put("value", value)
                is Long -> entry.put("type", "long").put("value", value)
                is Float -> entry.put("type", "float").put("value", value.toDouble())
                is Set<*> -> {
                    val values = JSONArray()
                    value.filterIsInstance<String>().forEach { values.put(it) }
                    entry.put("type", "string_set").put("value", values)
                }
            }
            snapshot.put(key, entry)
        }
        val payload = JSONObject()
            .put("format", "LiliShopBackup")
            .put("version", 1)
            .put("createdAt", System.currentTimeMillis())
            .put("preferences", snapshot)
            .toString().toByteArray(Charsets.UTF_8)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(deriveBackupKey(password, salt), "AES"), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(payload)
        return BACKUP_MAGIC + salt + iv + encrypted
    }

    private fun restoreEncryptedBackup(bytes: ByteArray, password: String) {
        val headerSize = BACKUP_MAGIC.size + 16 + 12
        require(bytes.size > headerSize + 16) { "Archivo incompleto" }
        require(bytes.copyOfRange(0, BACKUP_MAGIC.size).contentEquals(BACKUP_MAGIC)) { "Formato desconocido" }
        val salt = bytes.copyOfRange(BACKUP_MAGIC.size, BACKUP_MAGIC.size + 16)
        val ivStart = BACKUP_MAGIC.size + 16
        val iv = bytes.copyOfRange(ivStart, ivStart + 12)
        val encrypted = bytes.copyOfRange(headerSize, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(deriveBackupKey(password, salt), "AES"), GCMParameterSpec(128, iv))
        val root = JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
        require(root.optString("format") == "LiliShopBackup" && root.optInt("version") == 1) { "VersiÃ³n no compatible" }
        val values = root.getJSONObject("preferences")
        val editor = prefs.edit().clear()
        val keys = values.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = values.getJSONObject(key)
            when (entry.optString("type")) {
                "string" -> editor.putString(key, entry.optString("value"))
                "boolean" -> editor.putBoolean(key, entry.optBoolean("value"))
                "int" -> editor.putInt(key, entry.optInt("value"))
                "long" -> editor.putLong(key, entry.optLong("value"))
                "float" -> editor.putFloat(key, entry.optDouble("value").toFloat())
                "string_set" -> {
                    val array = entry.optJSONArray("value") ?: JSONArray()
                    val set = mutableSetOf<String>()
                    for (i in 0 until array.length()) set.add(array.optString(i))
                    editor.putStringSet(key, set)
                }
            }
        }
        check(editor.commit()) { "No se pudieron guardar los datos restaurados" }
    }

    // --------------------------------------------------
    // REGISTRO DE ACCESOS
    // --------------------------------------------------

    private fun showAccessLog() {
        if (!requireStoreManager()) return

        baseScreen(
            "Registro de accesos",
            "Actividad registrada en este telÃ©fono"
        )

        val logs = readLogs()

        if (logs.length() == 0) {
            content.addView(note("TodavÃ­a no hay actividad registrada."))
        }

        for (i in logs.length() - 1 downTo 0) {
            val item = logs.optJSONObject(i) ?: continue

            content.addView(note(
                "${item.optString("time")}\n" +
                "${item.optString("username")} Â· ${item.optString("action")}"
            ))
        }

        content.addView(button("Volver al menÃº") {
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

    private fun readProducts(): JSONArray = try {
        val products = JSONArray(prefs.getString(PRODUCTS_KEY, "[]"))
        var migrated = false
        for (i in 0 until products.length()) {
            val product = products.optJSONObject(i) ?: continue
            if (product.optString("id").isBlank()) {
                product.put("id", "PR-LEGACY-$i-${product.optLong("createdAt", 0L)}")
                migrated = true
            }
            if (!product.has("stock")) {
                // Los productos antiguos no tenÃ­an control de unidades: no se inventa una existencia.
                product.put("stock", 0)
                migrated = true
            }
            if (!product.has("code")) { product.put("code", ""); migrated = true }
            if (!product.has("lot")) { product.put("lot", ""); migrated = true }
            if (!product.has("stockMovements")) { product.put("stockMovements", JSONArray()); migrated = true }
        }
        if (migrated) saveProducts(products)
        products
    } catch (_: Exception) {
        JSONArray()
    }

    private fun saveProducts(products: JSONArray): Boolean {
        return prefs.edit().putString(PRODUCTS_KEY, products.toString()).commit()
    }

    // Guarda inventario e historial de pacas en una sola confirmaciÃ³n persistente.
    private fun saveProductsAndBatches(products: JSONArray, batches: JSONArray): Boolean {
        return prefs.edit()
            .putString(PRODUCTS_KEY, products.toString())
            .putString(BATCHES_KEY, batches.toString())
            .commit()
    }

    private fun appendCostHistory(
        product: JSONObject,
        oldCost: Double,
        newCost: Double,
        reason: String
    ) {
        val history = product.optJSONArray("costHistory") ?: JSONArray()
        history.put(JSONObject().apply {
            put("oldCost", oldCost)
            put("newCost", newCost)
            put("reason", reason)
            put("timestamp", System.currentTimeMillis())
            put("username", currentUser?.optString("username") ?: "")
        })
        product.put("costHistory", history)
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
        if (isStoreManager(user)) return true
        if (permission == COSTS || permission == EXPENSES || permission == INVESTMENTS ||
            permission == MARGINS || permission == PROFITS || permission == CASH ||
            permission == EMPLOYEES || permission == BACKUPS || permission == ACCESS_LOG ||
            permission == PRODUCT_CREATE) return false
        return contains(user.optJSONArray("permissions") ?: JSONArray(), permission)
    }

    private fun isTemporaryDelegateActive(user: JSONObject): Boolean {
        return user.optString("role") == WORKER &&
            user.optBoolean("active", true) &&
            user.optLong("temporaryAdminUntil", 0L) > System.currentTimeMillis()
    }

    private fun isStoreManager(user: JSONObject): Boolean =
        user.optString("role") == ADMIN || isTemporaryDelegateActive(user)

    private fun expireDelegationIfNeeded(user: JSONObject) {
        val expiry = user.optLong("temporaryAdminUntil", 0L)
        if (user.optString("role") == WORKER && expiry > 0L && expiry <= System.currentTimeMillis()) {
            user.put("temporaryAdminUntil", 0L)
            val users = readUsers(); replaceUser(users, user); saveUsers(users)
            logEvent(user.optString("username"), "FinalizÃ³ automÃ¡ticamente la delegaciÃ³n temporal de administraciÃ³n")
        }
    }

    private fun requireStoreManager(): Boolean {
        val user = currentUser
        if (user != null) expireDelegationIfNeeded(user)
        val ok = user != null && isStoreManager(user)
        if (!ok) toast("Esta funciÃ³n requiere autorizaciÃ³n administrativa vigente.")
        return ok
    }

    private fun formatDateTime(timestamp: Long): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))

    private fun contains(array: JSONArray, value: String): Boolean {
        for (i in 0 until array.length()) {
            if (array.optString(i) == value) return true
        }
        return false
    }

    private fun requireAdmin(): Boolean {
        val ok = currentUser?.optString("role") == ADMIN

        if (!ok) {
            toast("Esta funciÃ³n estÃ¡ reservada a la administradora.")
        }

        return ok
    }

    private fun lockKey(username: String): String {
        // SHA-256 evita colisiones sencillas entre nombres de usuario distintos.
        val normalized = username.trim().lowercase(Locale.ROOT)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(Charsets.UTF_8))
        val suffix = digest.joinToString("") { b -> "%02x".format(b) }
        return "login_lock_$suffix"
    }

    private fun logEvent(username: String, action: String) {
        val logs = readLogs()

        logs.put(JSONObject().apply {
            put("username", username)
            put("action", action)
            put("timestamp", System.currentTimeMillis())
            put("device", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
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
