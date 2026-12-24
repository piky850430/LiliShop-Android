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
import android.widget.ImageView
import android.text.InputType
import android.view.Gravity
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
            logEvent(user.optString("username"), "Cierre automÃÂ¡tico por inactividad")
            currentUser = null
            salesCart.clear()
            selectedDiscountId = ""
            posSearchQuery = ""
            showLogin()
            toast("SesiÃÂ³n cerrada por inactividad.")
        }
    }

    private val categories = listOf(
        "Hombre", "Mujer", "NiÃÂ±os", "Ropa nueva",
        "Segunda mano", "Belleza", "Accesorios",
        "PerfumerÃÂ­a", "Zapatos", "Regalos",
        "Hogar", "Otros"
    )

    companion object {
        private const val USERS_KEY = "users_v2"
        private const val PRODUCTS_KEY = "products"
        private const val BATCHES_KEY = "purchase_batches"
        private const val CUSTOM_CATEGORIES_KEY = "custom_product_categories"
        private const val LOG_KEY = "access_log"
        private const val SALES_KEY = "sales_records_v1"
        private const val CASH_SESSIONS_KEY = "cash_sessions_v1"
        private const val CASH_MOVEMENTS_KEY = "cash_movements_v1"
        private const val DISCOUNT_RULES_KEY = "discount_rules_v1"
        private const val FINANCE_RECORDS_KEY = "finance_records_v1"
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
            COSTS to "Costos de mercancÃÂ­a y pacas",
            EXPENSES to "Gastos y pagos",
            INVESTMENTS to "Inversiones",
            MARGINS to "MÃÂ¡rgenes y recargos",
            PROFITS to "Ganancias y resultados",
            REPORTS to "Informes y estadÃÂ­sticas",
            EMPLOYEES to "Empleados, salarios y comisiones",
            DISCOUNTS to "Descuentos autorizados",
            PROMOTIONS to "Promociones",
            BACKUPS to "Copias de seguridad",
            ACCESS_LOG to "Registro de actividad"
        )

        // Permisos que la administradora puede asignar a trabajadores.
        // Los datos financieros sensibles y la ediciÃÂ³n de precios quedan reservados
        // a la administradora principal o a una delegaciÃÂ³n temporal vigente.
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
     * SharedPreferences("lili_shop_data") con contraseÃÂ±as en texto plano.
     * La contraseÃÂ±a se convierte inmediatamente a PBKDF2 con salt individual.
     */
    private fun migrateLegacyLocalDataIfNeeded() {
        try {
            val legacyPrefs = getSharedPreferences("lili_shop_data", MODE_PRIVATE)

            // Cuentas: migraciÃÂ³n de contraseÃÂ±as antiguas en texto plano a PBKDF2.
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
                        logEvent("sistema", "MigrÃÂ³ cuentas antiguas y protegiÃÂ³ sus contraseÃÂ±as")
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

            // CategorÃÂ­as personalizadas: las categorÃÂ­as estÃÂ¡ndar ya estÃÂ¡n en el cÃÂ³digo.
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
            // La migraciÃÂ³n es conservadora: nunca elimina el almacenamiento anterior.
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
            LinearLayout.LayoutParams.MATCH_PARENT, 190
        ))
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
    // CONFIGURACIÃÂN INICIAL DE ADMINISTRADORA
    // --------------------------------------------------

    private fun showFirstAdminSetup() {
        baseScreen(
            "Lili Shop",
            "ConfiguraciÃÂ³n inicial ÃÂ· Crear cuenta administradora"
        )
        addBrandLogo()
        content.addView(section("Cuenta principal"))

        val username = field("Nombre de usuario")
        val password = field("ContraseÃÂ±a (mÃÂ­nimo 8 caracteres)", password = true)
        val confirm = field("Repetir contraseÃÂ±a", password = true)

        content.addView(label("Usuario"))
        content.addView(username)
        content.addView(label("ContraseÃÂ±a"))
        content.addView(password)
        content.addView(label("Confirmar contraseÃÂ±a"))
        content.addView(confirm)

        content.addView(button("Crear cuenta administradora") {
            val u = username.text.toString().trim()
            val p = password.text.toString()

            if (u.length < 3 || !u.matches(Regex("[A-Za-z0-9._-]{3,32}"))) {
                toast("El usuario debe tener entre 3 y 32 caracteres y usar solo letras, nÃÂºmeros, punto, guion o guion bajo.")
                return@button
            }

            if (p.length < 8) {
                toast("La contraseÃÂ±a debe tener al menos 8 caracteres.")
                return@button
            }

            if (p != confirm.text.toString()) {
                toast("Las contraseÃÂ±as no coinciden.")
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
            logEvent(u, "CreÃÂ³ la cuenta administradora")
            showHome()
        })

        content.addView(note(
            "Esta configuraciÃÂ³n se realiza una sola vez en este telÃÂ©fono. " +
            "Guarda la contraseÃÂ±a en un lugar seguro."
        ))
    }

    // --------------------------------------------------
    // INICIO DE SESIÃÂN
    // --------------------------------------------------

    private fun showLogin() {
        handler.removeCallbacks(idleTimeout)
        currentUser = null

        baseScreen("Lili Shop", "Inicio de sesiÃÂ³n")
        addBrandLogo()
        content.addView(section("Acceso a la aplicaciÃÂ³n"))

        val username = field("Nombre de usuario")
        val password = field("ContraseÃÂ±a", password = true)

        content.addView(label("Usuario"))
        content.addView(username)
        content.addView(label("ContraseÃÂ±a"))
        content.addView(password)

        content.addView(button("Entrar") {
            val u = username.text.toString().trim()
            val p = password.text.toString()

            if (u.isBlank() || p.isBlank()) {
                toast("Escribe tu usuario y contraseÃÂ±a.")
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
                    toast("Usuario o contraseÃÂ±a incorrectos. Intentos: $attempts de $MAX_ATTEMPTS.")
                }

                return@button
            }

            prefs.edit()
                .remove(lockKey + "_attempts")
                .remove(lockKey + "_until")
                .apply()

            currentUser = match
            logEvent(u, "Inicio de sesiÃÂ³n")
            showHome()
        })

        content.addView(note(
            "Cada persona debe utilizar su propia cuenta. " +
            "Si tu cuenta estÃÂ¡ bloqueada, solicita ayuda a la administradora."
        ))
    }

    // --------------------------------------------------
    // MENÃÂ SEGÃÂN EL TIPO DE CUENTA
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
            if (ownerAdmin) "Panel de administraciÃÂ³n" else if (delegated) "AdministraciÃÂ³n temporal" else "Panel de trabajadores",
            "Bienvenido/a, $displayName ÃÂ· ${if (ownerAdmin) "Administradora" else if (delegated) "Encargada temporal" else "Trabajador/a"}"
        )

        if (storeManager) {
            content.addView(note(if (delegated) {
                "DelegaciÃÂ³n temporal activa hasta ${formatDateTime(user.optLong("temporaryAdminUntil"))}. Tus acciones quedan registradas. No puedes modificar permisos permanentes ni la cuenta principal."
            } else {
                "Acceso principal de administraciÃÂ³n de Lili Shop."
            }))

            content.addView(section("Resumen general"))
            addDashboardCard("Productos registrados", products.length().toString(), "Abrir inventario") { showInventory() }
            addDashboardCard("Trabajadores activos", activeWorkers.toString(), "Ver trabajadores") {
                if (ownerAdmin) showWorkers()
                else showModulePending("Trabajadores", "La encargada temporal puede consultar la operaciÃÂ³n, pero la creaciÃÂ³n de cuentas y los permisos permanentes siguen reservados a la administradora principal.")
            }

            content.addView(section("Productos e inventario"))
            content.addView(button("Registrar producto") { showProductForm() })
            content.addView(button("Consultar inventario y costos") { showInventory() })

            content.addView(section("Ventas y caja"))
            content.addView(button("Ventas y punto de venta") { showPointOfSale() })
            content.addView(button("Historial de ventas") { showSalesHistory() })
            content.addView(button("Caja y cierre de caja") { showCashManagement() })

            content.addView(section("Finanzas y resultados"))
            content.addView(button("Resumen econÃÂ³mico y ganancias") { showFinancialSummary() })
            content.addView(button("Registrar gasto o pago") { showFinanceRecordForm("EXPENSE") })
            content.addView(button("Registrar salario o comisiÃÂ³n pagada") { showFinanceRecordForm("PAYROLL") })
            content.addView(button("Registrar pago de impuestos") { showFinanceRecordForm("TAX") })
            content.addView(button("Registrar inversiÃÂ³n o aporte") { showFinanceRecordForm("INVESTMENT") })
            content.addView(button("Historial financiero") { showFinanceHistory() })
            content.addView(button("Costos de mercancÃÂ­a y pacas") {
                showModulePending("Costos de mercancÃÂ­a y pacas", "La distribuciÃÂ³n de costos por lote y el historial de tasas de cambio se completarÃÂ¡n en la siguiente fase financiera.")
            })
            content.addView(button("MÃÂ¡rgenes y recargos") { showModulePending("MÃÂ¡rgenes y recargos", "Se calcularÃÂ¡n cuando estÃÂ©n completos los costos histÃÂ³ricos por lote.") })
            content.addView(button("Informes y estadÃÂ­sticas") { showReports(30) })

            content.addView(section("Personal y control"))
            if (ownerAdmin) content.addView(button("Trabajadores, permisos y delegaciones") { showWorkers() })
            else content.addView(note("La delegaciÃÂ³n no permite crear cuentas ni conceder permisos permanentes."))
            content.addView(button("Descuentos autorizados y promociones") { showDiscountManagement() })
            content.addView(button("Copias de seguridad y recuperaciÃÂ³n") { showBackupManagement() })
            content.addView(button("Registro de actividad") { showAccessLog() })
            if (ownerAdmin) content.addView(button("Identidad de este dispositivo") { showDeviceIdentity() })
            if (ownerAdmin) content.addView(button("Servidor local y conexiÃ³n Wi-Fi") { showLanServerPanel() })
            if (ownerAdmin) content.addView(button("Registrar y autorizar telÃ©fonos") { showAuthorizedDevices() })
            if (ownerAdmin) content.addView(button("Asignar existencias por telÃ©fono") { showInventoryReservations() })
            if (ownerAdmin) content.addView(button("Intercambio de datos") { showUnifiedTransferCenter() })
        } else {
            val assigned = user.optJSONArray("permissions") ?: JSONArray()
            content.addView(section("Mis mÃÂ³dulos autorizados"))
            var shown = 0
            for ((key, moduleName) in workerPermissionModules) {
                if (!contains(assigned, key)) continue
                shown++
                val implemented = key == INVENTORY || key == PRICE || key == SALES || key == "MY_SALES"
                addDashboardCard(
                    moduleName,
                    if (implemented) "Disponible segÃÂºn los permisos de tu cuenta" else "Permiso asignado; funciÃÂ³n todavÃÂ­a en desarrollo",
                    if (implemented) "Abrir mÃÂ³dulo" else "Consultar estado"
                ) {
                    when (key) {
                        INVENTORY, PRICE -> showInventory()
                        SALES -> showPointOfSale()
                        "MY_SALES" -> showMySales()
                        ACCESS_LOG -> showModulePending(moduleName, "El registro de actividad detallado estÃÂ¡ reservado a la administraciÃÂ³n.")
                        else -> showModulePending(moduleName, "Este permiso estÃÂ¡ guardado en tu cuenta. La funciÃÂ³n se habilitarÃÂ¡ cuando su mÃÂ³dulo estÃÂ© implementado y probado.")
                    }
                }
            }
            if (shown == 0) {
                content.addView(note("Tu cuenta todavÃÂ­a no tiene mÃÂ³dulos asignados. Solicita a la administradora que configure tus permisos."))
            }
            content.addView(note("Solo verÃÂ¡s los mÃÂ³dulos que la administradora haya autorizado para tu cuenta."))
            content.addView(section("Dispositivo"))
            content.addView(button("Ver ID de este telÃÂ©fono para registrarlo") { showDeviceIdentity() })
            content.addView(button("Probar conexiÃ³n con el Samsung administrador") { showLanConnectionTest() })
            if (hasPermission(user, SALES)) {
                content.addView(button("Intercambio de datos") { showUnifiedTransferCenter() })
            }
        }

        content.addView(section("Mi cuenta"))
        content.addView(button("Cambiar mi contraseÃÂ±a") { changeOwnPassword() })
        content.addView(button("Cerrar sesiÃÂ³n") {
            if (user.optString("role") == ADMIN) stopLanServer()
            logEvent(user.optString("username"), "CerrÃÂ³ sesiÃÂ³n")
            salesCart.clear()
            selectedDiscountId = ""
            posSearchQuery = ""
            currentUser = null
            handler.removeCallbacks(idleTimeout)
            showLogin()
        })
        content.addView(note("Esta versiÃÂ³n todavÃÂ­a guarda los datos en este telÃÂ©fono. La sincronizaciÃÂ³n segura entre dispositivos se desarrollarÃÂ¡ en su etapa correspondiente."))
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
            setPadding(16, 12, 16, 12)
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
        baseScreen(title, "MÃÂ³dulo previsto en el plan de desarrollo")
        content.addView(note(description))
        content.addView(note(
            "Este acceso no muestra cifras inventadas ni datos de otros mÃÂ³dulos. " +
            "Se activarÃÂ¡ cuando su tarea correspondiente estÃÂ© implementada y probada."
        ))
        content.addView(button("Volver al panel") { showHome() })
    }

    // --------------------------------------------------
    // VENTAS Y PUNTO DE VENTA
    // --------------------------------------------------

    private fun readSales(): JSONArray = try {
        JSONArray(prefs.getString(SALES_KEY, "[]"))
    } catch (_: Exception) { JSONArray() }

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
        val searchField = field("Buscar por nombre o cÃÂ³digo")
        searchField.setText(posSearchQuery)
        content.addView(searchField)
        content.addView(button("Buscar") { posSearchQuery = searchField.text.toString().trim(); showPointOfSale() })
        if (posSearchQuery.isNotBlank()) content.addView(button("Limpiar bÃÂºsqueda") { posSearchQuery = ""; showPointOfSale() })
        content.addView(section("Productos disponibles"))
        if (available.isEmpty()) content.addView(note("No hay productos con existencias disponibles."))
        for (p in available) {
            val id = p.optString("id")
            val sellable = availableQuantityForCurrentDevice(id, p.optInt("stock", 0))
            content.addView(note("${p.optString("name")}\nCÃÂ³digo: ${p.optString("code").ifBlank { "Sin cÃÂ³digo" }} ÃÂ· ${p.optString("category")}\nUnidades disponibles para este telÃ©fono: $sellable Â· Precio: ${money(p.optDouble("price", 0.0))} USD"))
            content.addView(button("AÃÂ±adir al carrito") {
                val latest = readProducts(); val index = findProductIndex(latest, id)
                if (index < 0) { toast("El producto ya no estÃÂ¡ disponible."); showPointOfSale(); return@button }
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
        if (salesCart.isEmpty()) content.addView(note("El carrito estÃÂ¡ vacÃÂ­o."))
        else {
            for (id in salesCart.keys.toList()) {
                val index = findProductIndex(latestProducts, id)
                val p = if (index >= 0) latestProducts.optJSONObject(index) else null
                if (p == null) { salesCart.remove(id); continue }
                val qty = salesCart[id] ?: 0
                val lineTotal = p.optDouble("price", 0.0) * qty
                total += lineTotal
                content.addView(note("${p.optString("name")}\nCantidad: $qty ÃÂ· Importe: ${money(lineTotal)} USD"))
                val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                actions.addView(button("Ã¢ÂÂ") { val n = (salesCart[id] ?: 0) - 1; if (n <= 0) salesCart.remove(id) else salesCart[id] = n; showPointOfSale() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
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
        if (salesCart.isEmpty()) { toast("El carrito estÃÂ¡ vacÃÂ­o."); return }
        val user = currentUser ?: run { showLogin(); return }
        val rules = eligibleDiscountRules(user, salesCart, readProducts())
        val labels = mutableListOf("Sin descuento")
        val eligible = mutableListOf<JSONObject?>()
        eligible.add(null)
        for (i in 0 until rules.length()) {
            val rule = rules.optJSONObject(i) ?: continue
            labels.add("${rule.optString("name")} ÃÂ· ${discountValueLabel(rule)}")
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
            "PromociÃÂ³n: ${rule.optString("name")}\nSubtotal: ${money(calc.optDouble("subtotal"))} USD\nDescuento: ${money(calc.optDouble("discountAmount"))} USD\nTotal: ${money(calc.optDouble("total"))} USD"
        }
        AlertDialog.Builder(this).setTitle("MÃÂ©todo de pago")
            .setMessage(preview)
            .setSingleChoiceItems(methods, selected) { _, which -> selected = which }
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Confirmar cobro") { _, _ -> completeSale(methods[selected], rule) }.show()
    }

    private fun completeSale(paymentMethod: String, discountRule: JSONObject? = null) {
        val user = currentUser ?: run { showLogin(); return }
        if (!hasPermission(user, SALES)) { toast("No tienes permiso para completar ventas."); return }
        if (salesCart.isEmpty()) { toast("El carrito estÃÂ¡ vacÃÂ­o."); return }
        if (discountRule != null) {
            val stillEligible = eligibleDiscountRules(user, salesCart, readProducts())
            val valid = (0 until stillEligible.length()).any { stillEligible.optJSONObject(it)?.optString("id") == discountRule.optString("id") }
            if (!valid) {
                toast("La promociÃÂ³n ya no estÃÂ¡ vigente o tu cuenta no estÃÂ¡ autorizada. Revisa el carrito.")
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
        // Venta, existencias y entrada de efectivo se guardan en una sola confirmaciÃÂ³n local.
        val saved = editor.commit()
        if (!saved) { toast("No se pudo guardar la venta. No se confirmÃÂ³ el cobro."); return }
        salesCart.clear(); selectedDiscountId = ""
        logEvent(user.optString("username"), "CompletÃÂ³ venta $saleId por ${money(total)} USD; descuento ${money(discountAmount)} USD; pago $paymentMethod")
        AlertDialog.Builder(this).setTitle("Venta registrada")
            .setMessage("NÃÂºmero: $saleId\nSubtotal: ${money(subtotal)} USD\nDescuento: ${money(discountAmount)} USD\nTOTAL: ${money(total)} USD\nPago: $paymentMethod\nVendedor: ${user.optString("displayName")}")
            .setPositiveButton("Aceptar") { _, _ -> showHome() }.show()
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
            // Distribuye el descuento de compra entre las lÃÂ­neas para que la suma
            // de los importes por artÃÂ­culo coincida con el total de la venta.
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
        if (!isStoreManager(user)) { toast("Solo la administraciÃÂ³n puede crear o modificar promociones."); showHome(); return }
        baseScreen("Descuentos y promociones", "La administraciÃÂ³n define las reglas; los trabajadores solo aplican las autorizadas.")
        content.addView(button("Crear descuento o promociÃÂ³n") { showDiscountForm(null) })
        content.addView(button("Consultar productos de baja rotaciÃÂ³n") { showSlowMovingProducts() })
        content.addView(section("Reglas registradas"))
        val rules = readDiscountRules()
        if (rules.length() == 0) content.addView(note("TodavÃÂ­a no hay descuentos ni promociones."))
        for (i in rules.length() - 1 downTo 0) {
            val rule = rules.optJSONObject(i) ?: continue
            val status = if (rule.optBoolean("enabled", true)) "ACTIVA (segÃÂºn vigencia)" else "DESACTIVADA"
            val typeLabel = if (rule.optString("type") == "ITEM") "Por producto" else "Por compra"
            val target = when {
                rule.optString("productId").isNotBlank() -> "Producto: ${rule.optString("productName", rule.optString("productId"))}"
                rule.optString("category").isNotBlank() -> "CategorÃÂ­a: ${rule.optString("category")}"
                else -> "Todos los productos elegibles"
            }
            content.addView(note("${rule.optString("name")} ÃÂ· $status\n$typeLabel ÃÂ· ${discountValueLabel(rule)}\n$target\nCompra mÃÂ­nima: ${money(rule.optDouble("minPurchase"))} USD ÃÂ· Cantidad mÃÂ­nima: ${rule.optInt("minQuantity")}\nDesde: ${if (rule.optLong("activeFrom") > 0) formatDateTime(rule.optLong("activeFrom")) else "Sin lÃÂ­mite"}\nHasta: ${if (rule.optLong("activeUntil") > 0) formatDateTime(rule.optLong("activeUntil")) else "Sin lÃÂ­mite"}"))
            content.addView(button("Editar: ${rule.optString("name")}") { showDiscountForm(rule) })
            content.addView(button(if (rule.optBoolean("enabled", true)) "Desactivar" else "Activar") {
                val fresh = readDiscountRules()
                val index = (0 until fresh.length()).firstOrNull { fresh.optJSONObject(it)?.optString("id") == rule.optString("id") }
                if (index == null) { toast("La regla ya no existe."); showDiscountManagement(); return@button }
                val updated = fresh.optJSONObject(index) ?: return@button
                updated.put("enabled", !updated.optBoolean("enabled", true))
                if (saveDiscountRules(fresh)) {
                    logEvent(user.optString("username"), "${if (updated.optBoolean("enabled")) "ActivÃÂ³" else "DesactivÃÂ³"} promociÃÂ³n ${updated.optString("name")}")
                    showDiscountManagement()
                } else toast("No se pudo guardar el cambio.")
            })
        }
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showSlowMovingProducts() {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("Este informe estÃÂ¡ reservado a la administraciÃÂ³n."); return }
        baseScreen("Productos de baja rotaciÃÂ³n", "Productos con existencias y sin ventas registradas en los ÃÂºltimos 30 dÃÂ­as")
        val products = readProducts()
        val sales = readSales()
        val cutoff = System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1000L
        val soldRecently = mutableSetOf<String>()
        for (i in 0 until sales.length()) {
            val sale = sales.optJSONObject(i) ?: continue
            if (sale.optLong("timestamp", 0L) < cutoff || sale.optString("status") != "COMPLETED") continue
            val items = sale.optJSONArray("items") ?: JSONArray()
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                soldRecently.add(item.optString("productId"))
            }
        }
        var count = 0
        for (i in 0 until products.length()) {
            val product = products.optJSONObject(i) ?: continue
            val id = product.optString("id")
            if (product.optInt("stock", 0) <= 0 || id in soldRecently) continue
            count++
            content.addView(note("${product.optString("name")} ÃÂ· ${product.optString("category")}\nCÃÂ³digo: ${product.optString("code")} ÃÂ· Existencia: ${product.optInt("stock")}\nPrecio actual: ${money(product.optDouble("price"))} USD"))
            content.addView(button("Crear descuento para ${product.optString("name")}") {
                val seed = JSONObject().apply {
                    put("type", "ITEM"); put("productId", id); put("productName", product.optString("name"))
                    put("category", ""); put("valueType", "PERCENT"); put("enabled", true)
                    put("minPurchase", 0.0); put("minQuantity", 0)
                }
                showDiscountForm(null, id)
            })
        }
        if (count == 0) content.addView(note("No se encontraron productos con existencias sin ventas durante los ÃÂºltimos 30 dÃÂ­as."))
        content.addView(button("Volver a descuentos") { showDiscountManagement() })
    }

    private fun showDiscountForm(existing: JSONObject?, presetProductId: String = "") {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("No tienes autorizaciÃÂ³n para modificar promociones."); return }
        val name = field("Nombre o concepto de la promociÃÂ³n")
        name.setText(existing?.optString("name").orEmpty())
        val type = spinner(listOf("Por compra completa", "Por producto o categorÃÂ­a"))
        type.setSelection(if (existing?.optString("type") == "ITEM" || presetProductId.isNotBlank()) 1 else 0)
        val valueType = spinner(listOf("Porcentaje (%)", "Importe fijo (USD)"))
        valueType.setSelection(if (existing?.optString("valueType") == "AMOUNT") 1 else 0)
        val value = field("Valor del descuento", decimal = true)
        value.setText(if (existing != null) existing.optString("value") else "")
        val categoryOptions = listOf("Todas las categorÃÂ­as") + (categories + readCustomCategories()).distinct()
        val category = spinner(categoryOptions)
        val oldCategory = existing?.optString("category").orEmpty()
        category.setSelection(categoryOptions.indexOf(oldCategory).coerceAtLeast(0))
        val product = spinner(listOf("Todos los productos") + (0 until readProducts().length()).mapNotNull { readProducts().optJSONObject(it)?.let { p -> "${p.optString("name")} [${p.optString("id")}]" } })
        val productIds = mutableListOf("")
        val productArray = readProducts()
        for (i in 0 until productArray.length()) productIds.add(productArray.optJSONObject(i)?.optString("id").orEmpty())
        val oldProductIndex = productIds.indexOf(existing?.optString("productId")?.takeIf { it.isNotBlank() } ?: presetProductId).coerceAtLeast(0)
        product.setSelection(oldProductIndex)
        val minPurchase = field("Compra mÃÂ­nima en USD (0 = sin mÃÂ­nimo)", decimal = true)
        minPurchase.setText(existing?.optString("minPurchase", "0") ?: "0")
        val minQuantity = field("Cantidad mÃÂ­nima (0 = sin mÃÂ­nimo)", decimal = true)
        minQuantity.setText(existing?.optString("minQuantity", "0") ?: "0")
        val starts = field("Inicio dd/MM/aaaa HH:mm (vacÃÂ­o = inmediato)")
        val ends = field("Fin dd/MM/aaaa HH:mm (vacÃÂ­o = sin vencimiento)")
        starts.setText(existing?.optLong("activeFrom")?.takeIf { it > 0 }?.let { formatDateTime(it) }.orEmpty())
        ends.setText(existing?.optLong("activeUntil")?.takeIf { it > 0 }?.let { formatDateTime(it) }.orEmpty())
        val users = field("Usuarios autorizados separados por coma (vacÃÂ­o = todos con permiso)")
        val allowed = existing?.optJSONArray("authorizedUsers") ?: JSONArray()
        val allowedNames = (0 until allowed.length()).map { allowed.optString(it) }
        users.setText(allowedNames.joinToString(","))
        val enabled = CheckBox(this).apply { text = "PromociÃÂ³n habilitada"; isChecked = existing?.optBoolean("enabled", true) ?: true }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0)
            addView(label("Nombre / concepto")); addView(name)
            addView(label("Tipo")); addView(type)
            addView(label("Modalidad")); addView(valueType)
            addView(label("Valor")); addView(value)
            addView(label("CategorÃÂ­a aplicable")); addView(category)
            addView(label("Producto especÃÂ­fico (si se elige, prevalece sobre categorÃÂ­a)")); addView(product)
            addView(label("Condiciones")); addView(minPurchase); addView(minQuantity)
            addView(label("Vigencia")); addView(starts); addView(ends)
            addView(label("QuiÃÂ©n puede aplicarla")); addView(users); addView(enabled)
        }
        AlertDialog.Builder(this).setTitle(if (existing == null) "Nueva promociÃÂ³n" else "Editar promociÃÂ³n")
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
                            toast("Revisa los datos: valor, mÃÂ­nimos y fechas deben ser vÃÂ¡lidos. El porcentaje no puede superar 100%.")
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
                        if (!saveDiscountRules(fresh)) { toast("No se pudo guardar la promociÃÂ³n."); return@setOnClickListener }
                        logEvent(user.optString("username"), "${if (existing == null) "CreÃÂ³" else "ModificÃÂ³"} promociÃÂ³n ${rule.optString("name")}")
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

    // Lectura y cÃÂ¡lculo de caja. Cada funciÃÂ³n devuelve tipos concretos para evitar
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
            toast("La caja estÃÂ¡ reservada a la administradora o a una delegaciÃÂ³n vigente.")
            showHome()
            return
        }
        baseScreen("Caja y cierre de caja", "Control de efectivo ÃÂ· Solo administraciÃÂ³n")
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
                    toast("Escribe un importe inicial vÃÂ¡lido, igual o mayor que cero.")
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
                logEvent(user.optString("username"), "AbriÃÂ³ caja $id con fondo inicial ${money(amount)} USD")
                toast("Caja abierta correctamente.")
                showCashManagement()
            })
        } else {
            val id = active.optString("id")
            val (incoming, outgoing, sales) = cashSessionTotals(id, movements)
            val expected = active.optDouble("openingAmount", 0.0) + incoming + sales - outgoing
            content.addView(note(
                "ESTADO: CAJA ABIERTA\nNÃÂºmero: $id\nApertura: ${formatDateTime(active.optLong("openedAt"))}\nResponsable: ${active.optString("openedBy")}\nFondo inicial: ${money(active.optDouble("openingAmount"))} USD\nEntradas manuales: ${money(incoming)} USD\nVentas en efectivo: ${money(sales)} USD\nSalidas: ${money(outgoing)} USD\nEFECTIVO ESPERADO: ${money(expected)} USD"
            ))
            content.addView(section("Movimientos de la sesiÃÂ³n"))
            var movementCount = 0
            for (i in movements.length() - 1 downTo 0) {
                val movement = movements.optJSONObject(i) ?: continue
                if (movement.optString("sessionId") != id || movement.optString("type") == "OPENING") continue
                movementCount++
                val movementName = when (movement.optString("type")) {
                    "IN" -> "ENTRADA"
                    "OUT" -> "SALIDA"
                    "SALE" -> "VENTA EN EFECTIVO"
                    else -> movement.optString("type")
                }
                val sign = if (movement.optString("type") == "OUT") "Ã¢ÂÂ" else "+"
                content.addView(note("$movementName ÃÂ· ${formatDateTime(movement.optLong("timestamp"))}\n$sign${money(movement.optDouble("amount"))} USD ÃÂ· ${movement.optString("note")}\nRegistrÃÂ³: ${movement.optString("username")}"))
            }
            if (movementCount == 0) content.addView(note("No hay movimientos adicionales en esta sesiÃÂ³n."))
            content.addView(section("Registrar movimiento"))
            content.addView(button("Registrar entrada de efectivo") { showCashMovementDialog(active, "IN") })
            content.addView(button("Registrar salida de efectivo") { showCashMovementDialog(active, "OUT") })
            content.addView(section("Arqueo y cierre"))
            val counted = field("Efectivo contado en USD", decimal = true)
            content.addView(label("Cuenta fÃÂ­sicamente el efectivo e introduce el total")); content.addView(counted)
            content.addView(button("Revisar y cerrar caja") {
                val actual = numberOrNull(counted.text.toString())
                if (actual == null || !actual.isFinite() || actual < 0.0) {
                    toast("Escribe el efectivo contado, igual o mayor que cero.")
                    return@button
                }
                val latestSessions = readCashSessions()
                val latestActive = currentOpenCashSession(latestSessions)
                if (latestActive == null || latestActive.optString("id") != id) {
                    toast("La sesiÃÂ³n de caja cambiÃÂ³. Actualiza la pantalla."); showCashManagement(); return@button
                }
                val latestMovements = readCashMovements()
                val expectedNow = expectedCash(latestActive, latestMovements)
                val difference = actual - expectedNow
                AlertDialog.Builder(this)
                    .setTitle("Confirmar cierre de caja")
                    .setMessage("Efectivo esperado: ${money(expectedNow)} USD\nEfectivo contado: ${money(actual)} USD\nDiferencia: ${money(difference)} USD\n\nEl cierre quedarÃÂ¡ registrado y no se podrÃÂ¡ reabrir desde esta pantalla.")
                    .setNegativeButton("Volver", null)
                    .setPositiveButton("Confirmar cierre") { _, _ ->
                        val freshSessions = readCashSessions()
                        val fresh = currentOpenCashSession(freshSessions)
                        if (fresh == null || fresh.optString("id") != id) {
                            toast("La caja ya no estÃÂ¡ abierta. Actualiza la pantalla."); showCashManagement(); return@setPositiveButton
                        }
                        val closedAt = System.currentTimeMillis()
                        fresh.put("status", "CLOSED"); fresh.put("closedAt", closedAt)
                        fresh.put("closedBy", user.optString("username")); fresh.put("expectedAmount", expectedNow)
                        fresh.put("countedAmount", actual); fresh.put("difference", difference)
                        val saved = prefs.edit().putString(CASH_SESSIONS_KEY, freshSessions.toString()).commit()
                        if (!saved) { toast("No se pudo guardar el cierre."); return@setPositiveButton }
                        logEvent(user.optString("username"), "CerrÃÂ³ caja $id; esperado ${money(expectedNow)} USD, contado ${money(actual)} USD, diferencia ${money(difference)} USD")
                        AlertDialog.Builder(this).setTitle("Caja cerrada")
                            .setMessage("Diferencia registrada: ${money(difference)} USD.\nEl cierre quedÃÂ³ guardado.")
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
                "${session.optString("id")} ÃÂ· ${formatDateTime(session.optLong("openedAt"))}\nCerrÃÂ³: ${session.optString("closedBy")} ÃÂ· ${formatDateTime(session.optLong("closedAt"))}\nEsperado: ${money(session.optDouble("expectedAmount"))} USD ÃÂ· Contado: ${money(session.optDouble("countedAmount"))} USD\nDiferencia: ${money(session.optDouble("difference"))} USD"
            ))
        }
        if (closedCount == 0) content.addView(note("TodavÃÂ­a no hay cierres de caja."))
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showCashMovementDialog(session: JSONObject, type: String) {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("No tienes autorizaciÃÂ³n para modificar la caja."); return }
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
                            toast("La caja ya no estÃÂ¡ abierta. Actualiza la pantalla."); dialog.dismiss(); showCashManagement(); return@setOnClickListener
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
                        logEvent(user.optString("username"), "RegistrÃÂ³ ${if (type == "IN") "entrada" else "salida"} de caja por ${money(amount)} USD: $reason")
                        dialog.dismiss(); showCashManagement()
                    }
                }
                dialog.show()
            }
    }

    // --------------------------------------------------
    // FINANZAS: REGISTROS Y RESUMEN ECONÃÂMICO
    // --------------------------------------------------

    private fun readFinanceRecords(): JSONArray = try {
        JSONArray(prefs.getString(FINANCE_RECORDS_KEY, "[]"))
    } catch (_: Exception) { JSONArray() }

    private fun saveFinanceRecords(records: JSONArray): Boolean =
        prefs.edit().putString(FINANCE_RECORDS_KEY, records.toString()).commit()

    private fun financeTypeLabel(type: String): String = when (type) {
        "PAYROLL" -> "Salario/comisiÃÂ³n"
        "TAX" -> "Pago de impuesto"
        "INVESTMENT" -> "InversiÃÂ³n/aporte"
        else -> "Gasto"
    }

    private fun showFinanceRecordForm(type: String) {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("La informaciÃÂ³n financiera estÃÂ¡ reservada a la administraciÃÂ³n."); showHome(); return }
        val amountField = field("Importe en USD", decimal = true)
        val categoryField = field(when (type) {
            "PAYROLL" -> "Nombre del trabajador y concepto"
            "TAX" -> "Tipo de impuesto u obligaciÃÂ³n"
            "INVESTMENT" -> "Tipo de inversiÃÂ³n o aporte"
            else -> "CategorÃÂ­a: alquiler, electricidad, transporte..."
        })
        val detailField = field("DescripciÃÂ³n o comprobante (opcional)")
        val workerField = if (type == "PAYROLL") field("Usuario del trabajador (opcional)") else null
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 8, 28, 0)
            addView(label("Importe en USD")); addView(amountField)
            addView(label("CategorÃÂ­a o destinatario")); addView(categoryField)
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
                            toast("Indica un importe vÃÂ¡lido mayor que cero y una categorÃÂ­a o destinatario.")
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
                        logEvent(user.optString("username"), "RegistrÃÂ³ ${financeTypeLabel(type)} por ${money(amount)} USD: $category")
                        dialog.dismiss(); showFinancialSummary()
                    }
                }
                dialog.show()
            }
    }

    private fun showFinancialSummary() {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("El resumen financiero es exclusivo de administraciÃÂ³n."); showHome(); return }
        baseScreen("Resumen econÃÂ³mico", "Importes registrados en este dispositivo ÃÂ· USD")
        val sales = readSales(); val records = readFinanceRecords()
        var revenue = 0.0; var discounts = 0.0; var cogs = 0.0; var salesWithoutCost = 0
        for (i in 0 until sales.length()) {
            val sale = sales.optJSONObject(i) ?: continue
            if (sale.optString("status") != "COMPLETED") continue
            revenue += sale.optDouble("total", 0.0).coerceAtLeast(0.0)
            discounts += sale.optDouble("discountAmount", 0.0).coerceAtLeast(0.0)
            val items = sale.optJSONArray("items") ?: JSONArray(); var saleHasCost = true
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                if (!item.has("lineCost")) { saleHasCost = false; continue }
                cogs += item.optDouble("lineCost", 0.0).coerceAtLeast(0.0)
            }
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
        val operatingResult = grossProfit - expenses - payroll
        val afterTaxPayments = operatingResult - taxes
        content.addView(section("Ventas"))
        content.addView(note("Ventas netas registradas: ${money(revenue)} USD\nDescuentos aplicados: ${money(discounts)} USD\nCosto de mercancÃÂ­a vendida conocido: ${money(cogs)} USD"))
        content.addView(section("Resultado calculado"))
        content.addView(note("Margen bruto estimado: ${money(grossProfit)} USD\nGastos registrados: ${money(expenses)} USD\nSalarios y comisiones pagados: ${money(payroll)} USD\nResultado antes de pagos de impuestos: ${money(operatingResult)} USD\nImpuestos pagados registrados: ${money(taxes)} USD\nResultado despuÃÂ©s de pagos registrados: ${money(afterTaxPayments)} USD"))
        content.addView(section("Inversiones y calidad de los datos"))
        content.addView(note("Inversiones/aportes registrados: ${money(investments)} USD\nVentas antiguas sin costo histÃÂ³rico guardado: $salesWithoutCost\nLas inversiones no se descuentan automÃÂ¡ticamente del resultado operativo."))
        if (salesWithoutCost > 0) content.addView(note("ATENCIÃÂN: el costo de mercancÃÂ­a de algunas ventas anteriores no quedÃÂ³ guardado. Por eso el resultado no representa todavÃÂ­a la ganancia real completa. Las ventas nuevas guardarÃÂ¡n una copia del costo unitario al momento de vender."))
        content.addView(note("Este resumen usa solo los registros guardados en este telÃÂ©fono. No incluye todavÃÂ­a reservas automÃÂ¡ticas, impuestos calculados por normativa cubana, salarios pendientes ni sincronizaciÃÂ³n entre dispositivos."))
        content.addView(button("Registrar gasto") { showFinanceRecordForm("EXPENSE") })
        content.addView(button("Registrar salario o comisiÃÂ³n pagada") { showFinanceRecordForm("PAYROLL") })
        content.addView(button("Registrar pago de impuesto") { showFinanceRecordForm("TAX") })
        content.addView(button("Registrar inversiÃÂ³n o aporte") { showFinanceRecordForm("INVESTMENT") })
        content.addView(button("Ver historial financiero") { showFinanceHistory() })
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showFinanceHistory() {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("El historial financiero es exclusivo de administraciÃÂ³n."); showHome(); return }
        baseScreen("Historial financiero", "Gastos, nÃÂ³minas, impuestos e inversiones registrados")
        val records = readFinanceRecords()
        if (records.length() == 0) content.addView(note("TodavÃÂ­a no hay registros financieros."))
        for (i in records.length() - 1 downTo 0) {
            val r = records.optJSONObject(i) ?: continue
            val worker = r.optString("workerUsername").takeIf { it.isNotBlank() }?.let { "\nTrabajador: $it" } ?: ""
            content.addView(note("${financeTypeLabel(r.optString("type"))} ÃÂ· ${r.optString("category")}\nImporte: ${money(r.optDouble("amount"))} USD\nFecha: ${formatDateTime(r.optLong("timestamp"))}$worker\n${r.optString("description")}\nRegistrado por: ${r.optString("createdBy")}"))
        }
        content.addView(button("Volver al resumen econÃÂ³mico") { showFinancialSummary() })
    }

    private fun showReports(days: Int) {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) {
            toast("Los informes generales y financieros estÃÂ¡n reservados a administraciÃÂ³n.")
            showHome()
            return
        }
        val periodLabel = when (days) { 7 -> "ÃÂltimos 7 dÃÂ­as"; 30 -> "ÃÂltimos 30 dÃÂ­as"; else -> "Todo el historial" }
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
            if (sale.optString("status") != "COMPLETED" || timestamp < start) continue
            saleCount++
            val total = sale.optDouble("total", 0.0).coerceAtLeast(0.0)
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
                val qty = item.optInt("quantity", 0).coerceAtLeast(0)
                val lineTotal = item.optDouble("lineTotal", item.optDouble("unitPrice", 0.0) * qty).coerceAtLeast(0.0)
                val old = products[name] ?: (0 to 0.0)
                products[name] = (old.first + qty) to (old.second + lineTotal)
                if (item.has("lineCost")) knownCost += item.optDouble("lineCost", 0.0).coerceAtLeast(0.0)
                else hasCost = false
            }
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
        baseScreen("Informes y estadÃÂ­sticas", "$periodLabel ÃÂ· importes en USD ÃÂ· datos de este dispositivo")
        content.addView(section("Seleccionar perÃÂ­odo"))
        content.addView(button("ÃÂltimos 7 dÃÂ­as") { showReports(7) })
        content.addView(button("ÃÂltimos 30 dÃÂ­as") { showReports(30) })
        content.addView(button("Todo el historial") { showReports(0) })
        content.addView(section("Resumen de ventas"))
        content.addView(note("Ventas completadas: $saleCount\nIngresos netos registrados: ${money(revenue)} USD\nDescuentos aplicados: ${money(discountTotal)} USD\nCosto conocido de mercancÃÂ­a vendida: ${money(knownCost)} USD"))
        content.addView(section("Resultado econÃÂ³mico registrado"))
        content.addView(note("Margen bruto estimado: ${money(gross)} USD\nGastos: ${money(expenses)} USD\nSalarios y comisiones pagados: ${money(payroll)} USD\nResultado antes de impuestos pagados: ${money(operating)} USD\nImpuestos pagados: ${money(taxes)} USD\nInversiones/aportes: ${money(investments)} USD (no se restan como gasto operativo)"))
        content.addView(section("Productos mÃÂ¡s vendidos"))
        if (products.isEmpty()) content.addView(note("No hay ventas en este perÃÂ­odo."))
        products.entries.sortedByDescending { it.value.first }.take(10).forEachIndexed { index, entry ->
            content.addView(note("${index + 1}. ${entry.key}\nUnidades: ${entry.value.first} ÃÂ· Importe vendido: ${money(entry.value.second)} USD"))
        }
        content.addView(section("Ventas por trabajador"))
        if (sellers.isEmpty()) content.addView(note("No hay ventas registradas en este perÃÂ­odo."))
        sellers.entries.sortedByDescending { it.value.second }.forEach { entry ->
            content.addView(note("${entry.key}\nOperaciones: ${entry.value.first} ÃÂ· Total vendido: ${money(entry.value.second)} USD"))
        }
        content.addView(section("MÃÂ©todos de pago"))
        paymentMethods.forEach { entry ->
            content.addView(note("${entry.key}: ${entry.value.first} ventas ÃÂ· ${money(entry.value.second)} USD"))
        }
        content.addView(section("Calidad y lÃÂ­mites de los datos"))
        content.addView(note("Ventas que contienen al menos un artÃÂ­culo sin costo histÃÂ³rico: $salesMissingCost\nEl resultado es estimado y puede estar incompleto si faltan costos, gastos, salarios, impuestos o registros. Los informes no sustituyen la contabilidad ni calculan obligaciones fiscales cubanas."))
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showSalesHistory() {
        val user = currentUser ?: run { showLogin(); return }
        if (!isStoreManager(user)) { toast("El historial general estÃÂ¡ reservado a la administraciÃÂ³n."); showHome(); return }
        baseScreen("Historial de ventas", "Ventas completadas registradas en este dispositivo")
        val sales = readSales()
        if (sales.length() == 0) content.addView(note("TodavÃÂ­a no hay ventas registradas."))
        for (i in sales.length() - 1 downTo 0) {
            val sale = sales.optJSONObject(i) ?: continue
            val items = sale.optJSONArray("items") ?: JSONArray()
            val names = (0 until items.length()).mapNotNull { j -> items.optJSONObject(j)?.let { "${it.optString("name")} x${it.optInt("quantity")}" } }.joinToString(", ")
            val subtotal = sale.optDouble("subtotal", sale.optDouble("total"))
            val discount = sale.optDouble("discountAmount", 0.0)
            val discountLabel = if (discount > 0.0) "\nDescuento: ${sale.optString("discountName", "PromociÃÂ³n")} ÃÂ· ${money(discount)} USD" else ""
            content.addView(note("Venta: ${sale.optString("id")}\nFecha: ${formatDateTime(sale.optLong("timestamp"))}\nVendedor: ${sale.optString("sellerName")}\nSubtotal: ${money(subtotal)} USD$discountLabel\nTotal: ${money(sale.optDouble("total"))} ${sale.optString("currency", "USD")}\nPago: ${sale.optString("paymentMethod")}\nArtÃÂ­culos: $names"))
        }
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun showMySales() {
        val user = currentUser ?: run { showLogin(); return }
        if (!hasPermission(user, "MY_SALES")) { toast("No tienes permiso para consultar tus ventas."); showHome(); return }
        baseScreen("Mis ventas y comisiones", "Solo se muestran las ventas de tu propia cuenta")
        val sales = readSales(); var count = 0; var total = 0.0
        for (i in 0 until sales.length()) { val sale = sales.optJSONObject(i) ?: continue; if (sale.optString("sellerUsername") == user.optString("username")) { count++; total += sale.optDouble("total", 0.0) } }
        content.addView(note("Ventas completadas: $count\nImporte vendido: ${money(total)} USD\nComisiÃÂ³n: pendiente de configurar por la administradora."))
        for (i in sales.length() - 1 downTo 0) {
            val sale = sales.optJSONObject(i) ?: continue
            if (sale.optString("sellerUsername") == user.optString("username")) content.addView(note("${sale.optString("id")} ÃÂ· ${formatDateTime(sale.optLong("timestamp"))}\nTotal: ${money(sale.optDouble("total"))} USD ÃÂ· ${sale.optString("paymentMethod")}"))
        }
        content.addView(button("Volver al panel") { showHome() })
    }

    // --------------------------------------------------
    // GESTIÃÂN DE TRABAJADORES
    // --------------------------------------------------

    private fun showWorkers() {
        if (!requireAdmin()) return

        baseScreen("Trabajadores", "Cuentas, permisos individuales y delegaciÃÂ³n temporal")
        content.addView(section("Crear trabajador"))

        val display = field("Nombre del trabajador")
        val username = field("Nombre de usuario")
        val password = field("ContraseÃÂ±a inicial (mÃÂ­nimo 8 caracteres)", password = true)
        content.addView(label("Nombre")); content.addView(display)
        content.addView(label("Usuario")); content.addView(username)
        content.addView(label("ContraseÃÂ±a inicial")); content.addView(password)
        content.addView(note("Selecciona ahora los mÃÂ³dulos que tendrÃÂ¡ esta persona. Puedes modificarlos mÃÂ¡s adelante."))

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
                toast("Revisa el nombre, el usuario y la contraseÃÂ±a. El usuario debe tener 3 a 32 caracteres vÃÂ¡lidos y la contraseÃÂ±a al menos 8 caracteres.")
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
            logEvent(currentUser?.optString("username") ?: "", "CreÃÂ³ trabajador $userName con ${permissions.length()} permisos")
            toast("Trabajador creado con ${permissions.length()} mÃÂ³dulos asignados.")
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
            val delegationText = if (delegated) "\nADMINISTRACIÃÂN TEMPORAL ACTIVA hasta ${formatDateTime(until)}" else ""
            content.addView(note(
                "${worker.optString("displayName")} ÃÂ· @${worker.optString("username")} ÃÂ· ${if (active) "Activo" else "Desactivado"}$delegationText\nMÃÂ³dulos (${selectedNames.size}): ${if (selectedNames.isEmpty()) "Ninguno" else selectedNames.joinToString(", ")}"
            ))
            content.addView(button(if (active) "Desactivar cuenta" else "Activar cuenta") {
                worker.put("active", !active)
                if (!active) worker.put("temporaryAdminUntil", 0L)
                replaceUser(users, worker); saveUsers(users)
                logEvent(currentUser?.optString("username") ?: "", "${if (active) "DesactivÃÂ³" else "ActivÃÂ³"} ${worker.optString("username")}")
                showWorkers()
            })
            content.addView(button("Editar mÃÂ³dulos y permisos") { editPermissions(worker) })
            content.addView(button("${if (delegated) "Revocar" else "Conceder"} administraciÃÂ³n temporal") {
                if (delegated) revokeTemporaryAdministration(worker) else grantTemporaryAdministration(worker)
            })
            content.addView(button("Restablecer contraseÃÂ±a") { resetWorkerPassword(worker) })
        }
        if (count == 0) content.addView(note("TodavÃÂ­a no hay trabajadores registrados."))
        content.addView(note("La administraciÃÂ³n temporal concede acceso a los mÃÂ³dulos operativos y financieros, pero no permite cambiar la cuenta principal ni concederse permisos permanentes. La revocaciÃÂ³n y el vencimiento se registran."))
        content.addView(button("Volver al panel") { showHome() })
    }

    private fun editPermissions(worker: JSONObject) {
        if (!requireAdmin()) return
        val keys = workerPermissionModules.map { it.first }
        val choices = workerPermissionModules.map { it.second }.toTypedArray()
        val currentPermissions = worker.optJSONArray("permissions") ?: JSONArray()
        val selected = BooleanArray(keys.size) { index -> contains(currentPermissions, keys[index]) }
        AlertDialog.Builder(this)
            .setTitle("MÃÂ³dulos de ${worker.optString("displayName")}")
            .setMultiChoiceItems(choices, selected) { _, which, checked -> selected[which] = checked }
            .setPositiveButton("Guardar permisos") { _, _ ->
                val permissions = JSONArray()
                for (i in keys.indices) if (selected[i]) permissions.put(keys[i])
                worker.put("permissions", permissions)
                val users = readUsers(); replaceUser(users, worker); saveUsers(users)
                logEvent(currentUser?.optString("username") ?: "", "ActualizÃÂ³ mÃÂ³dulos de ${worker.optString("username")}")
                toast("Permisos actualizados.")
                showWorkers()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun grantTemporaryAdministration(worker: JSONObject) {
        if (!requireAdmin()) return
        if (!worker.optBoolean("active", true)) {
            toast("Activa la cuenta antes de conceder una delegaciÃÂ³n.")
            return
        }
        val hoursInput = field("DuraciÃÂ³n en horas (1 a 720)", decimal = false).apply { setText("24") }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 8, 28, 0)
            addView(note("La delegaciÃÂ³n comienza al confirmar y vence automÃÂ¡ticamente. Puedes revocarla antes de tiempo."))
            addView(hoursInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Delegar administraciÃÂ³n de la tienda")
            .setMessage("Trabajadora: ${worker.optString("displayName")}")
            .setView(box)
            .setPositiveButton("Activar delegaciÃÂ³n") { _, _ ->
                val hours = hoursInput.text.toString().trim().toIntOrNull()
                if (hours == null || hours !in 1..720) {
                    toast("Indica una duraciÃÂ³n entre 1 y 720 horas.")
                    return@setPositiveButton
                }
                val expiry = System.currentTimeMillis() + hours * 60L * 60L * 1000L
                worker.put("temporaryAdminUntil", expiry)
                val users = readUsers(); replaceUser(users, worker); saveUsers(users)
                logEvent(currentUser?.optString("username") ?: "", "ConcediÃÂ³ administraciÃÂ³n temporal a ${worker.optString("username")} por $hours horas; vence ${formatDateTime(expiry)}")
                toast("DelegaciÃÂ³n activada por $hours horas.")
                showWorkers()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun revokeTemporaryAdministration(worker: JSONObject) {
        if (!requireAdmin()) return
        worker.put("temporaryAdminUntil", 0L)
        val users = readUsers(); replaceUser(users, worker); saveUsers(users)
        logEvent(currentUser?.optString("username") ?: "", "RevocÃÂ³ administraciÃÂ³n temporal de ${worker.optString("username")}")
        toast("DelegaciÃÂ³n revocada.")
        showWorkers()
    }

    private fun resetWorkerPassword(worker: JSONObject) {
        if (!requireAdmin()) return

        val newPassword = field("Nueva contraseÃÂ±a", password = true)
        val confirm = field("Repetir contraseÃÂ±a", password = true)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(newPassword)
            addView(confirm)
        }

        AlertDialog.Builder(this)
            .setTitle("Restablecer contraseÃÂ±a")
            .setMessage("Cuenta: ${worker.optString("username")}")
            .setView(layout)
            .setPositiveButton("Guardar") { _, _ ->
                val p = newPassword.text.toString()

                if (p.length < 8 || p != confirm.text.toString()) {
                    toast("La contraseÃÂ±a debe tener 8 caracteres y coincidir.")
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

                // Un restablecimiento autorizado tambiÃÂ©n libera un bloqueo local previo.
                val key = lockKey(worker.optString("username"))
                prefs.edit()
                    .remove(key + "_attempts")
                    .remove(key + "_until")
                    .apply()

                logEvent(
                    currentUser?.optString("username") ?: "",
                    "RestableciÃÂ³ contraseÃÂ±a de ${worker.optString("username")}"
                )

                toast("ContraseÃÂ±a restablecida.")
                showWorkers()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // --------------------------------------------------
    // CAMBIO DE CONTRASEÃÂA PERSONAL
    // --------------------------------------------------

    private fun changeOwnPassword() {
        val user = currentUser ?: return

        val oldPassword = field("ContraseÃÂ±a actual", password = true)
        val newPassword = field("Nueva contraseÃÂ±a", password = true)
        val confirm = field("Repetir nueva contraseÃÂ±a", password = true)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(oldPassword)
            addView(newPassword)
            addView(confirm)
        }

        AlertDialog.Builder(this)
            .setTitle("Cambiar contraseÃÂ±a")
            .setView(layout)
            .setPositiveButton("Guardar") { _, _ ->
                if (!verifyPassword(
                    oldPassword.text.toString(),
                    user.optString("salt"),
                    user.optString("passwordHash")
                )) {
                    toast("La contraseÃÂ±a actual no es correcta.")
                    return@setPositiveButton
                }

                val p = newPassword.text.toString()

                if (p.length < 8 || p != confirm.text.toString()) {
                    toast("La nueva contraseÃÂ±a debe tener 8 caracteres y coincidir.")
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
                    "CambiÃÂ³ su contraseÃÂ±a"
                )

                toast("ContraseÃÂ±a actualizada.")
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
            "Datos de identificaciÃÂ³n y valoraciÃÂ³n en USD. La existencia se controla por entradas de mercancÃÂ­a."
        )

        val name = field("DescripciÃÂ³n del producto").apply { setText(existing?.optString("name") ?: "") }
        val code = field("CÃÂ³digo interno o cÃÂ³digo de barras").apply { setText(existing?.optString("code") ?: "") }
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
        val preview = TextView(this).apply { textSize = 16f; setTextColor(0xFF7A1642.toInt()) }

        content.addView(label("DescripciÃÂ³n")); content.addView(name)
        content.addView(label("CÃÂ³digo / barras")); content.addView(code)
        content.addView(label("CategorÃÂ­a")); content.addView(category)
        content.addView(button("Crear una categorÃÂ­a personalizada") { showAddCategoryDialog() })
        content.addView(label("Estado de la mercancÃÂ­a")); content.addView(condition)
        content.addView(label("Paca o lote")); content.addView(lot)
        if (!editing) {
            content.addView(label("Cantidad inicial")); content.addView(quantity)
        } else {
            content.addView(note("Para aumentar o reducir existencias utiliza los movimientos de inventario. No cambies la cantidad desde la ficha del producto."))
        }
        content.addView(label("Costo unitario en USD")); content.addView(cost)
        content.addView(label("Recargo (%)")); content.addView(markup)
        content.addView(preview)

        content.addView(button("Calcular precio de venta") {
            val c = numberOrNull(cost.text.toString())
            val m = numberOrNull(markup.text.toString())
            if (c == null || m == null || c < 0 || m < 0) {
                toast("Introduce un costo y recargo vÃÂ¡lidos."); return@button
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
                toast("Revisa la descripciÃÂ³n, cantidad, costo y recargo."); return@button
            }
            if (productCode.isNotBlank()) {
                for (i in 0 until products.length()) {
                    val other = products.optJSONObject(i) ?: continue
                    if (other.optString("code").equals(productCode, true) && other.optString("id") != existing?.optString("id")) {
                        toast("Ese cÃÂ³digo ya estÃÂ¡ asignado a otro producto."); return@button
                    }
                }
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
            saveProducts(products)
            logEvent(currentUser?.optString("username") ?: "", if (editing) "EditÃÂ³ producto $productName" else "RegistrÃÂ³ producto $productName con existencia inicial ${initialQty.toInt()}")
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
        // Costos, mÃÂ¡rgenes y valoraciÃÂ³n financiera nunca se muestran a trabajadores.
        val canViewCosts = admin
        val canViewMargins = admin
        if (!canViewInventory && !canViewPrices) {
            toast("No tienes permiso para consultar inventario ni precios."); showHome(); return
        }
        baseScreen(
            if (canViewInventory) "Inventario" else "Consulta de precios",
            when {
                admin -> "Vista administrativa ÃÂ· Existencias, lotes y valoraciÃÂ³n"
                canViewInventory && canViewPrices -> "Vista de trabajador ÃÂ· Inventario y precios autorizados"
                canViewInventory -> "Vista de trabajador ÃÂ· Inventario sin precios"
                else -> "Vista de trabajador ÃÂ· Solo precios de venta"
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
        if (products.length() == 0) content.addView(note("TodavÃÂ­a no hay productos registrados."))
        for (i in products.length() - 1 downTo 0) {
            val p = products.optJSONObject(i) ?: continue
            val details = buildString {
                append(p.optString("name")); append("\n")
                append("CÃÂ³digo: ").append(p.optString("code").ifBlank { "Sin cÃÂ³digo" }); append("\n")
                append(p.optString("category")).append(" ÃÂ· ").append(p.optString("condition")); append("\n")
                if (p.optString("lot").isNotBlank()) append("Paca/lote: ${p.optString("lot")}\n")
                append("Existencia: ${p.optInt("stock", 0)} unidades")
                if (canViewCosts) append("\nCosto unitario: ${money(p.optDouble("cost"))} USD")
                if (canViewMargins) append("\nRecargo: ${money(p.optDouble("markup"))}%")
                if (canViewPrices) append("\nPrecio de venta: ${money(p.optDouble("price"))} USD")
            }
            content.addView(note(details))
            val id = p.optString("id")
            if (admin && id.isNotBlank()) {
                content.addView(button("AÃÂ±adir mercancÃÂ­a / actualizar costo") { showAddStock(id) })
                content.addView(button("Editar ficha del producto") { showProductForm(id) })
                content.addView(button("Ajustar existencia") { showStockAdjustment(id) })
            }
        }
        if (admin) {
            content.addView(button("Registrar producto nuevo") { showProductForm() })
            content.addView(button("Registrar paca y distribuir su costo") { showBatchDistribution() })
            content.addView(button("Historial de pacas") { showBatchHistory() })
        }
        content.addView(button("Volver al menÃÂº") { showHome() })
    }

    private fun showAddStock(productId: String) {
        if (!requireStoreManager()) return
        val products = readProducts()
        val index = (0 until products.length()).firstOrNull { products.optJSONObject(it)?.optString("id") == productId } ?: run { showInventory(); return }
        val p = products.optJSONObject(index) ?: run { showInventory(); return }
        baseScreen("Entrada de mercancÃÂ­a", p.optString("name"))
        val qty = field("Cantidad de unidades recibidas", decimal = true)
        val batchCost = field("Costo total asignado a estas unidades en USD", decimal = true)
        val lot = field("Paca o lote de procedencia").apply { setText(p.optString("lot")) }
        val info = note("Existencia actual: ${p.optInt("stock", 0)} unidades\nCosto promedio actual: ${money(p.optDouble("cost"))} USD")
        content.addView(info); content.addView(label("Cantidad recibida")); content.addView(qty)
        content.addView(label("Costo total asignado a estas unidades")); content.addView(batchCost)
        content.addView(note("Si compraste una paca con varios tipos de artÃÂ­culos, primero distribuye el costo total entre los productos. AquÃÂ­ se registra la parte del costo que corresponde a este producto; la aplicaciÃÂ³n obtiene el costo unitario."))
        content.addView(label("Paca/lote")); content.addView(lot)
        content.addView(button("Registrar entrada y recalcular costo promedio") {
            val q = numberOrNull(qty.text.toString())
            val totalBatchCost = numberOrNull(batchCost.text.toString())
            val oldQty = p.optInt("stock", 0).coerceAtLeast(0)
            val oldCost = p.optDouble("cost", 0.0)
            if (q == null || totalBatchCost == null || !q.isFinite() || !totalBatchCost.isFinite() || q <= 0 || q % 1.0 != 0.0 || totalBatchCost < 0) {
                toast("La cantidad debe ser un entero mayor que cero y el costo no puede ser negativo."); return@button
            }
            val newQty = q.toInt()
            val newStock = oldQty + newQty
            val incomingUnitCost = totalBatchCost / newQty
            val averageCost = if (newStock == 0) incomingUnitCost else ((oldQty * oldCost) + totalBatchCost) / newStock
            p.put("stock", newStock)
            p.put("cost", averageCost)
            val movements = p.optJSONArray("stockMovements") ?: JSONArray()
            movements.put(JSONObject().apply {
                put("type", "PURCHASE")
                put("quantity", newQty)
                put("totalCost", totalBatchCost)
                put("unitCost", incomingUnitCost)
                put("lot", lot.text.toString().trim())
                put("timestamp", System.currentTimeMillis())
            })
            p.put("stockMovements", movements)
            p.put("lot", lot.text.toString().trim())
            p.put("price", averageCost * (1 + p.optDouble("markup", 50.0) / 100))
            p.put("updatedAt", System.currentTimeMillis())
            saveProducts(products)
            logEvent(currentUser?.optString("username") ?: "", "Entrada de $newQty unidades de ${p.optString("name")}; costo promedio ${money(averageCost)} USD")
            toast("Entrada registrada. Costo promedio actualizado.")
            showInventory()
        })
        content.addView(button("Cancelar") { showInventory() })
    }


    private fun showBatchDistribution() {
        if (!requireStoreManager()) return
        val products = readProducts()
        if (products.length() == 0) {
            toast("Primero registra los productos que contiene la paca.")
            showProductForm()
            return
        }
        baseScreen("Registrar paca y distribuir costo", "El costo total se reparte segÃÂºn el valor relativo de los artÃÂ­culos. Si dejas el valor estimado en cero, se distribuye por unidades.")
        val lot = field("CÃÂ³digo o nombre de la paca")
        val totalCost = field("Costo total de compra de la paca en USD", decimal = true)
        val transport = field("Transporte y otros costos adicionales en USD (opcional)", decimal = true).apply { setText("0") }
        content.addView(label("IdentificaciÃÂ³n de la paca")); content.addView(lot)
        content.addView(label("Costo de compra")); content.addView(totalCost)
        content.addView(label("Costos adicionales")); content.addView(transport)
        content.addView(note("Para cada producto indica cuÃÂ¡ntas unidades llegaron. El valor estimado unitario sirve para repartir proporcionalmente el costo: por ejemplo, un abrigo puede recibir mÃÂ¡s costo que una media. No es el precio de venta."))
        data class Allocation(val product: JSONObject, val qty: EditText, val value: EditText)
        val rows = mutableListOf<Allocation>()
        for (i in 0 until products.length()) {
            val product = products.optJSONObject(i) ?: continue
            val rowTitle = label("${product.optString("name")} ÃÂ· ${product.optString("category")}")
            val qty = field("Unidades recibidas", decimal = true).apply { setText("0") }
            val value = field("Valor relativo estimado por unidad en USD", decimal = true).apply { setText("0") }
            content.addView(rowTitle); content.addView(qty); content.addView(value)
            rows.add(Allocation(product, qty, value))
        }
        content.addView(button("Distribuir costo y guardar paca") {
            val lotId = lot.text.toString().trim()
            val purchase = numberOrNull(totalCost.text.toString())
            val extra = numberOrNull(transport.text.toString()) ?: 0.0
            if (lotId.isBlank() || purchase == null || purchase <= 0.0 || extra < 0.0) {
                toast("Indica el nombre de la paca y un costo de compra vÃÂ¡lido."); return@button
            }
            val parsed = rows.mapNotNull { r ->
                val q = numberOrNull(r.qty.text.toString()) ?: 0.0
                val v = numberOrNull(r.value.text.toString()) ?: 0.0
                if (q < 0 || q % 1.0 != 0.0 || v < 0) null else Triple(r, q.toInt(), v)
            }
            if (parsed.size != rows.size || parsed.none { it.second > 0 } || parsed.any { it.second > 0 && it.third < 0 }) {
                toast("Revisa cantidades y valores estimados. Debe existir al menos un artÃÂ­culo."); return@button
            }
            val totalUnits = parsed.sumOf { it.second }
            val total = purchase + extra
            // No mezclar valores relativos con unidades: usar un mÃÂ©todo uniforme.
            val activeValues = parsed.filter { it.second > 0 }.map { it.third }
            val hasRelativeValues = activeValues.any { it > 0.0 }
            if (hasRelativeValues && activeValues.any { it <= 0.0 }) {
                toast("Para repartir por valor, introduce un valor estimado positivo en cada producto con unidades. Si no los conoces, deja todos en cero para repartir por unidades."); return@button
            }
            val weights = parsed.map { (_, q, v) ->
                if (q == 0) 0.0 else if (hasRelativeValues) q * v else q.toDouble()
            }
            val weightSum = weights.sum()
            if (weightSum <= 0.0) { toast("No se pudo calcular la distribuciÃÂ³n."); return@button }
            val batchId = "PAC-${System.currentTimeMillis()}"
            val allocations = JSONArray()
            parsed.forEachIndexed { idx, (r, q, _) ->
                if (q <= 0) return@forEachIndexed
                val product = r.product
                val allocatedCost = total * weights[idx] / weightSum
                val incomingUnit = allocatedCost / q
                val oldQty = product.optInt("stock", 0).coerceAtLeast(0)
                val oldCost = product.optDouble("cost", 0.0).coerceAtLeast(0.0)
                val newQty = oldQty + q
                val average = ((oldQty * oldCost) + allocatedCost) / newQty
                product.put("stock", newQty); product.put("cost", average)
                product.put("price", average * (1 + product.optDouble("markup", 50.0) / 100.0))
                product.put("lot", lotId); product.put("updatedAt", System.currentTimeMillis())
                val movements = product.optJSONArray("stockMovements") ?: JSONArray()
                movements.put(JSONObject().apply {
                    put("type", "BATCH_PURCHASE"); put("batchId", batchId); put("quantity", q)
                    put("totalCost", allocatedCost); put("unitCost", incomingUnit); put("lot", lotId)
                    put("timestamp", System.currentTimeMillis())
                })
                product.put("stockMovements", movements)
                allocations.put(JSONObject().apply {
                    put("productId", product.optString("id")); put("productName", product.optString("name"))
                    put("quantity", q); put("allocatedCost", allocatedCost); put("unitCost", incomingUnit)
                })
            }
            saveProducts(products)
            val batches = try { JSONArray(prefs.getString(BATCHES_KEY, "[]")) } catch (_: Exception) { JSONArray() }
            batches.put(JSONObject().apply {
                put("id", batchId); put("lot", lotId); put("purchaseCost", purchase); put("extraCost", extra)
                put("totalCost", total); put("totalUnits", totalUnits); put("allocations", allocations)
                put("timestamp", System.currentTimeMillis()); put("createdBy", currentUser?.optString("username") ?: "")
                put("allocationMethod", "VALOR_RELATIVO_O_UNIDADES")
            })
            prefs.edit().putString(BATCHES_KEY, batches.toString()).apply()
            logEvent(currentUser?.optString("username") ?: "", "RegistrÃÂ³ paca $lotId por ${money(total)} USD y distribuyÃÂ³ costo entre $totalUnits unidades")
            toast("Paca guardada. Costo distribuido y promedios actualizados.")
            showInventory()
        })
        content.addView(button("Cancelar") { showInventory() })
    }

    private fun showBatchHistory() {
        if (!requireStoreManager()) return
        baseScreen("Historial de pacas", "Costos y distribuciÃÂ³n registrados por la administradora.")
        val batches = try { JSONArray(prefs.getString(BATCHES_KEY, "[]")) } catch (_: Exception) { JSONArray() }
        if (batches.length() == 0) content.addView(note("TodavÃÂ­a no hay pacas registradas con distribuciÃÂ³n automÃÂ¡tica."))
        for (i in batches.length() - 1 downTo 0) {
            val b = batches.optJSONObject(i) ?: continue
            val date = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(b.optLong("timestamp")))
            val details = StringBuilder("Paca: ${b.optString("lot")}\nFecha: $date\nCosto de compra: ${money(b.optDouble("purchaseCost"))} USD\nCostos adicionales: ${money(b.optDouble("extraCost"))} USD\nCosto total distribuido: ${money(b.optDouble("totalCost"))} USD\nUnidades: ${b.optInt("totalUnits")}\n\nDistribuciÃÂ³n:")
            val allocations = b.optJSONArray("allocations") ?: JSONArray()
            for (j in 0 until allocations.length()) {
                val a = allocations.optJSONObject(j) ?: continue
                details.append("\nÃ¢ÂÂ¢ ${a.optString("productName")}: ${a.optInt("quantity")} unidades ÃÂ· ${money(a.optDouble("allocatedCost"))} USD ÃÂ· ${money(a.optDouble("unitCost"))} USD/unidad")
            }
            content.addView(note(details.toString()))
        }
        content.addView(button("Volver al inventario") { showInventory() })
    }

    private fun showStockAdjustment(productId: String) {
        if (!requireStoreManager()) return
        val products = readProducts()
        val index = (0 until products.length()).firstOrNull { products.optJSONObject(it)?.optString("id") == productId } ?: run { showInventory(); return }
        val p = products.optJSONObject(index) ?: run { showInventory(); return }
        baseScreen("Ajustar existencia", p.optString("name"))
        content.addView(note("Existencia actual: ${p.optInt("stock", 0)} unidades. Usa este ajuste para pÃÂ©rdidas, daÃÂ±os, conteos fÃÂ­sicos o correcciones justificadas."))
        val newQty = field("Nueva cantidad real", decimal = true).apply { setText(p.optInt("stock", 0).toString()) }
        val reason = field("Motivo obligatorio del ajuste")
        content.addView(label("Cantidad comprobada")); content.addView(newQty)
        content.addView(label("Motivo")); content.addView(reason)
        content.addView(button("Guardar ajuste") {
            val q = numberOrNull(newQty.text.toString())
            val why = reason.text.toString().trim()
            if (q == null || q < 0 || q % 1.0 != 0.0 || why.isBlank()) {
                toast("Introduce una cantidad entera vÃÂ¡lida y explica el motivo."); return@button
            }
            val old = p.optInt("stock", 0)
            p.put("stock", q.toInt()); p.put("updatedAt", System.currentTimeMillis())
            saveProducts(products)
            logEvent(currentUser?.optString("username") ?: "", "AjustÃÂ³ existencia de ${p.optString("name")}: $old a ${q.toInt()}. Motivo: $why")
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
        val input = field("Nombre de la nueva categorÃÂ­a")
        AlertDialog.Builder(this)
            .setTitle("CategorÃÂ­a personalizada")
            .setMessage("Ejemplos: Medias, SÃÂ¡banas, Abrigos.")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                val value = input.text.toString().trim()
                if (value.isBlank()) { toast("Escribe un nombre."); return@setPositiveButton }
                if (allProductCategories().any { it.equals(value, true) }) { toast("Esa categorÃÂ­a ya existe."); return@setPositiveButton }
                val values = JSONArray()
                readCustomCategories().forEach { values.put(it) }
                values.put(value)
                prefs.edit().putString(CUSTOM_CATEGORIES_KEY, values.toString()).apply()
                logEvent(currentUser?.optString("username") ?: "", "CreÃÂ³ categorÃÂ­a de producto: $value")
                toast("CategorÃÂ­a aÃÂ±adida. SelecciÃÂ³nala al registrar el producto.")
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
                    listOf("id", "timestamp", "sellerUsername", "sellerName", "subtotal", "discountAmount", "total", "currency", "paymentMethod", "discountId", "discountName").forEach { key -> if (sale.has(key)) put(key, sale.get(key)) }
                    put("items", safeItems); put("status", "COMPLETED"); put("sourceDeviceId", deviceId)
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
            val summary = "Productos recibidos: ${incomingProducts.length()}\nReservas actualizadas: ${reservations.length()}\nPermisos del trabajador actualizados.\nDescuentos recibidos: ${incomingDiscounts.length()}"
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
    // COPIAS DE SEGURIDAD CIFRADAS Y RECUPERACIÃÂN
    // --------------------------------------------------

    private fun showBackupManagement() {
        if (!requireAdmin()) return
        baseScreen("Copias de seguridad", "Respaldo cifrado de los datos guardados en este telÃÂ©fono")
        content.addView(note("El respaldo incluye los datos locales de Lili Shop: usuarios, inventario, lotes, ventas, caja, promociones, finanzas y registro de actividad. Se cifra con una contraseÃÂ±a que solo tÃÂº debes conservar."))
        content.addView(button("Crear copia cifrada") { askBackupPassword(false) })
        content.addView(button("Restaurar copia cifrada") { askBackupPassword(true) })
        content.addView(note("Guarda una copia fuera del telÃÂ©fono administrador. Si olvidas la contraseÃÂ±a de cifrado, no serÃÂ¡ posible recuperar el contenido."))
        content.addView(button("Volver al menÃÂº") { showHome() })
    }

    private fun askBackupPassword(restore: Boolean) {
        if (!requireAdmin()) return
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "ContraseÃÂ±a de respaldo (mÃÂ­nimo 10 caracteres)"
        }
        AlertDialog.Builder(this)
            .setTitle(if (restore) "ContraseÃÂ±a de la copia" else "Proteger la copia")
            .setMessage("Usa una contraseÃÂ±a fuerte y guÃÂ¡rdala en un lugar seguro. No es la contraseÃÂ±a de inicio de sesiÃÂ³n.")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Continuar") { _, _ ->
                val password = input.text.toString()
                if (password.length < 10) {
                    toast("La contraseÃÂ±a debe tener al menos 10 caracteres.")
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
                    logEvent(currentUser?.optString("username") ?: "", "CreÃÂ³ una copia de seguridad cifrada")
                    toast("Copia cifrada creada correctamente. GuÃÂ¡rdala fuera del telÃÂ©fono.")
                    showBackupManagement()
                }
                BACKUP_RESTORE_REQUEST -> {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("No se pudo leer el archivo seleccionado.")
                    AlertDialog.Builder(this)
                        .setTitle("Confirmar restauraciÃÂ³n")
                        .setMessage("La restauraciÃÂ³n reemplazarÃÂ¡ los datos locales actuales por los de la copia. Haz primero una copia del estado actual. ÃÂ¿Deseas continuar?")
                        .setNegativeButton("Cancelar", null)
                        .setPositiveButton("Restaurar") { _, _ ->
                            try {
                                restoreEncryptedBackup(bytes, password)
                                logEvent(currentUser?.optString("username") ?: "", "RestaurÃÂ³ una copia de seguridad cifrada")
                                toast("Datos restaurados. La aplicaciÃÂ³n volverÃÂ¡ a la pantalla de acceso.")
                                currentUser = null
                                showLogin()
                            } catch (e: Exception) {
                                toast("No se pudo restaurar: contraseÃÂ±a incorrecta o archivo daÃÂ±ado.")
                            }
                        }
                        .show()
                }
            }
        } catch (e: Exception) {
            toast("No se pudo completar la operaciÃÂ³n de respaldo.")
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
        require(root.optString("format") == "LiliShopBackup" && root.optInt("version") == 1) { "VersiÃÂ³n no compatible" }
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
            "Actividad registrada en este telÃÂ©fono"
        )

        val logs = readLogs()

        if (logs.length() == 0) {
            content.addView(note("TodavÃÂ­a no hay actividad registrada."))
        }

        for (i in logs.length() - 1 downTo 0) {
            val item = logs.optJSONObject(i) ?: continue

            content.addView(note(
                "${item.optString("time")}\n" +
                "${item.optString("username")} ÃÂ· ${item.optString("action")}"
            ))
        }

        content.addView(button("Volver al menÃÂº") {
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
                // Los productos antiguos no tenÃÂ­an control de unidades: no se inventa una existencia.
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

    private fun saveProducts(products: JSONArray) {
        prefs.edit().putString(PRODUCTS_KEY, products.toString()).apply()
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
            logEvent(user.optString("username"), "FinalizÃÂ³ automÃÂ¡ticamente la delegaciÃÂ³n temporal de administraciÃÂ³n")
        }
    }

    private fun requireStoreManager(): Boolean {
        val user = currentUser
        if (user != null) expireDelegationIfNeeded(user)
        val ok = user != null && isStoreManager(user)
        if (!ok) toast("Esta funciÃÂ³n requiere autorizaciÃÂ³n administrativa vigente.")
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
            toast("Esta funciÃÂ³n estÃÂ¡ reservada a la administradora.")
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
