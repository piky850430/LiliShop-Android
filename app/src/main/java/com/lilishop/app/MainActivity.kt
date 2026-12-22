package com.lilishop.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class MainActivity : Activity() {

    private val prefs by lazy {
        getSharedPreferences("lili_shop_data", Context.MODE_PRIVATE)
    }

    private val users = JSONArray()
    private val products = JSONArray()
    private val movements = JSONArray()
    private val accessLog = JSONArray()
    private val categories = JSONArray()

    private var currentUser = JSONObject()
    private var currentScreen = ""
    private var selectedProduct = -1

    private val adminRole = "Administradora"
    private val workerRole = "Trabajador"

    private val defaultCategories = arrayOf(
        "Hombre",
        "Mujer",
        "Niños",
        "Ropa nueva",
        "Segunda mano",
        "Belleza",
        "Accesorios",
        "Perfumería",
        "Zapatos",
        "Regalos",
        "Hogar",
        "Otros"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadData()
        initializeData()
        showLogin()
    }

    private fun loadData() {
        try {
            val savedUsers = prefs.getString("users", "[]") ?: "[]"
            val savedProducts = prefs.getString("products", "[]") ?: "[]"
            val savedMovements = prefs.getString("movements", "[]") ?: "[]"
            val savedLogs = prefs.getString("accessLog", "[]") ?: "[]"
            val savedCategories = prefs.getString("categories", "[]") ?: "[]"

            val u = JSONArray(savedUsers)
            val p = JSONArray(savedProducts)
            val m = JSONArray(savedMovements)
            val l = JSONArray(savedLogs)
            val c = JSONArray(savedCategories)

            for (i in 0 until u.length()) users.put(u.getJSONObject(i))
            for (i in 0 until p.length()) products.put(p.getJSONObject(i))
            for (i in 0 until m.length()) movements.put(m.getJSONObject(i))
            for (i in 0 until l.length()) accessLog.put(l.getJSONObject(i))
            for (i in 0 until c.length()) categories.put(c.getJSONObject(i))
        } catch (_: Exception) {
        }
    }

    private fun saveData() {
        prefs.edit()
            .putString("users", users.toString())
            .putString("products", products.toString())
            .putString("movements", movements.toString())
            .putString("accessLog", accessLog.toString())
            .putString("categories", categories.toString())
            .apply()
    }

    private fun initializeData() {
        if (users.length() == 0) {
            val admin = JSONObject()
            admin.put("id", UUID.randomUUID().toString())
            admin.put("name", "Administradora")
            admin.put("username", "admin")
            admin.put("password", "1234")
            admin.put("role", adminRole)
            admin.put("active", true)
            admin.put("permissions", JSONArray().put("ALL"))
            admin.put("delegated", false)
            users.put(admin)
            saveData()
        }

        if (categories.length() == 0) {
            for (category in defaultCategories) {
                categories.put(
                    JSONObject()
                        .put("name", category)
                        .put("custom", false)
                )
            }
            saveData()
        }
    }

    private fun logAction(action: String, details: String = "") {
        val entry = JSONObject()
        entry.put("date", now())
        entry.put("user", currentUser.optString("username", "sistema"))
        entry.put("action", action)
        entry.put("details", details)
        accessLog.put(entry)
        saveData()
    }

    private fun now(): String {
        return SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss",
            Locale.getDefault()
        ).format(Date())
    }

    private fun showLogin() {
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = Gravity.CENTER
        layout.setPadding(32, 40, 32, 40)
        layout.setBackgroundColor(0xFFFFF8FA.toInt())

        val title = TextView(this)
        title.text = "LILI SHOP"
        title.textSize = 32f
        title.setTextColor(0xFF9C174F.toInt())
        title.gravity = Gravity.CENTER
        title.typeface = Typeface.DEFAULT_BOLD
        layout.addView(title)

        val subtitle = TextView(this)
        subtitle.text = "Sistema de gestión de tienda"
        subtitle.textSize = 16f
        subtitle.gravity = Gravity.CENTER
        subtitle.setTextColor(0xFF555555.toInt())
        layout.addView(subtitle)

        val username = EditText(this)
        username.hint = "Usuario"
        username.inputType = InputType.TYPE_CLASS_TEXT
        layout.addView(username)

        val password = EditText(this)
        password.hint = "Contraseña"
        password.inputType =
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        layout.addView(password)

        val loginButton = Button(this)
        loginButton.text = "INICIAR SESIÓN"
        layout.addView(loginButton)

        val help = TextView(this)
        help.text = "Acceso inicial: admin / 1234"
        help.gravity = Gravity.CENTER
        help.textSize = 12f
        help.setTextColor(0xFF777777.toInt())
        layout.addView(help)

        setContentView(layout)

        loginButton.setOnClickListener {
            val userText = username.text.toString().trim()
            val passText = password.text.toString()

            var found: JSONObject? = null

            for (i in 0 until users.length()) {
                val user = users.optJSONObject(i) ?: continue
                if (
                    user.optString("username") == userText &&
                    user.optString("password") == passText &&
                    user.optBoolean("active", true)
                ) {
                    found = user
                    break
                }
            }

            if (found == null) {
                Toast.makeText(
                    this,
                    "Usuario o contraseña incorrectos",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                currentUser = found
                logAction("Inicio de sesión")
                showHome()
            }
        }
    }

    private fun baseScreen(titleText: String, subtitleText: String = ""): LinearLayout {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(20, 18, 20, 20)
        root.setBackgroundColor(0xFFFFF8FA.toInt())

        val title = TextView(this)
        title.text = titleText
        title.textSize = 24f
        title.setTextColor(0xFF9C174F.toInt())
        title.typeface = Typeface.DEFAULT_BOLD
        root.addView(title)

        if (subtitleText.isNotBlank()) {
            val subtitle = TextView(this)
            subtitle.text = subtitleText
            subtitle.textSize = 14f
            subtitle.setTextColor(0xFF555555.toInt())
            root.addView(subtitle)
        }

        val scroll = ScrollView(this)
        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(0, 12, 0, 12)
        scroll.addView(content)

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        return root
    }

    private fun addButton(
        layout: LinearLayout,
        text: String,
        action: () -> Unit
    ) {
        val button = Button(this)
        button.text = text
        button.isAllCaps = false
        layout.addView(
            button,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        button.setOnClickListener { action() }
    }

    private fun addText(
        layout: LinearLayout,
        text: String,
        size: Float = 16f
    ) {
        val view = TextView(this)
        view.text = text
        view.textSize = size
        view.setTextColor(0xFF333333.toInt())
        view.setPadding(4, 8, 4, 8)
        layout.addView(view)
    }

    private fun showHome() {
        currentScreen = "Inicio"
        val root = baseScreen(
            "LILI SHOP",
            "Bienvenida: ${currentUser.optString("name")}"
        )

        val content = root.getChildAt(1) as ScrollView
        val panel = content.getChildAt(0) as LinearLayout

        val role = currentUser.optString("role")
        addText(panel, "Perfil: $role", 16f)

        if (role == adminRole || hasPermission("ALL")) {
            addButton(panel, "Administración de trabajadores") {
                showWorkers()
            }
            addButton(panel, "Inventario y productos") {
                showInventory()
            }
            addButton(panel, "Entradas de mercancía y pacas") {
                showStockEntries()
            }
            addButton(panel, "Categorías") {
                showCategories()
            }
            addButton(panel, "Registro de accesos") {
                showAccessLog()
            }
            addButton(panel, "Punto de venta") {
                showModulePending("Punto de venta")
            }
            addButton(panel, "Caja") {
                showModulePending("Caja")
            }
            addButton(panel, "Gastos e inversiones") {
                showModulePending("Gastos e inversiones")
            }
            addButton(panel, "Costos, márgenes y ganancias") {
                showModulePending("Costos, márgenes y ganancias")
            }
            addButton(panel, "Informes") {
                showModulePending("Informes")
            }
            addButton(panel, "Descuentos y promociones") {
                showModulePending("Descuentos y promociones")
            }
            addButton(panel, "Copias de seguridad") {
                showModulePending("Copias de seguridad")
            }
        } else {
            addButton(panel, "Inventario y productos") {
                if (hasPermission("INVENTORY")) showInventory()
                else denied()
            }
            addButton(panel, "Punto de venta") {
                if (hasPermission("SALES")) showModulePending("Punto de venta")
                else denied()
            }
            addButton(panel, "Mis ventas y comisiones") {
                if (hasPermission("MY_SALES")) showModulePending("Mis ventas y comisiones")
                else denied()
            }
            addButton(panel, "Gastos e inversiones") {
                if (hasPermission("FINANCE")) showModulePending("Gastos e inversiones")
                else denied()
            }
        }

        addButton(panel, "Cerrar sesión") {
            logAction("Cierre de sesión")
            currentUser = JSONObject()
            showLogin()
        }

        setContentView(root)
    }

    private fun hasPermission(permission: String): Boolean {
        if (currentUser.optString("role") == adminRole) return true

        val permissions = currentUser.optJSONArray("permissions") ?: JSONArray()
        for (i in 0 until permissions.length()) {
            if (
                permissions.optString(i) == "ALL" ||
                permissions.optString(i) == permission
            ) return true
        }
        return false
    }

    private fun denied() {
        Toast.makeText(
            this,
            "No tienes autorización para acceder a este módulo",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun showModulePending(module: String) {
        currentScreen = module
        val root = baseScreen(module)

        val content = root.getChildAt(1) as ScrollView
        val panel = content.getChildAt(0) as LinearLayout

        addText(
            panel,
            "Este módulo está previsto para una siguiente etapa de desarrollo.",
            16f
        )
        addText(
            panel,
            "Todavía no está implementado para uso real.",
            14f
        )
        addButton(panel, "Volver al inicio") {
            showHome()
        }

        setContentView(root)
    }

    private fun showWorkers() {
        currentScreen = "Trabajadores"
        val root = baseScreen("Administración de trabajadores")

        val content = root.getChildAt(1) as ScrollView
        val panel = content.getChildAt(0) as LinearLayout

        addButton(panel, "Crear trabajador") {
            createWorker()
        }

        addButton(panel, "Delegar administración temporalmente") {
            showDelegation()
        }

        addText(panel, "Usuarios registrados:")

        for (i in 0 until users.length()) {
            val user = users.optJSONObject(i) ?: continue
            val name = user.optString("name")
            val username = user.optString("username")
            val role = user.optString("role")
            val active = user.optBoolean("active", true)

            addButton(
                panel,
                "$name ($username) - $role - ${if (active) "Activo" else "Inactivo"}"
            ) {
                editWorker(i)
            }
        }

        addButton(panel, "Volver") { showHome() }
        setContentView(root)
    }

    private fun createWorker() {
        val name = EditText(this)
        name.hint = "Nombre del trabajador"

        val username = EditText(this)
        username.hint = "Nombre de usuario"

        val password = EditText(this)
        password.hint = "Contraseña"
        password.inputType =
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(24, 12, 24, 12)
        layout.addView(name)
        layout.addView(username)
        layout.addView(password)

        val permissionChecks = LinkedHashMap<String, CheckBox>()
        val permissionOptions = listOf(
            "INVENTORY" to "Inventario",
            "SALES" to "Punto de venta",
            "MY_SALES" to "Mis ventas y comisiones",
            "FINANCE" to "Costos, gastos, inversiones y ganancias",
            "REPORTS" to "Informes"
        )

        addText(layout, "Módulos autorizados:")

        for ((key, label) in permissionOptions) {
            val check = CheckBox(this)
            check.text = label
            permissionChecks[key] = check
            layout.addView(check)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Crear trabajador")
            .setView(layout)
            .setPositiveButton("Guardar", null)
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                val u = username.text.toString().trim()
                val p = password.text.toString()

                if (n.isBlank() || u.isBlank() || p.isBlank()) {
                    Toast.makeText(
                        this,
                        "Completa todos los datos",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                if (usernameExists(u)) {
                    Toast.makeText(
                        this,
                        "Ese nombre de usuario ya existe",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                val permissions = JSONArray()
                for ((key, check) in permissionChecks) {
                    if (check.isChecked) permissions.put(key)
                }

                val worker = JSONObject()
                worker.put("id", UUID.randomUUID().toString())
                worker.put("name", n)
                worker.put("username", u)
                worker.put("password", p)
                worker.put("role", workerRole)
                worker.put("active", true)
                worker.put("permissions", permissions)
                worker.put("delegated", false)

                users.put(worker)
                saveData()
                logAction("Creación de trabajador", u)
                dialog.dismiss()
                showWorkers()
            }
        }

        dialog.show()
    }

    private fun usernameExists(username: String, exceptIndex: Int = -1): Boolean {
        for (i in 0 until users.length()) {
            if (i == exceptIndex) continue
            val user = users.optJSONObject(i) ?: continue
            if (user.optString("username").equals(username, true)) return true
        }
        return false
    }

    private fun editWorker(index: Int) {
        val user = users.optJSONObject(index) ?: return

        if (user.optString("role") == adminRole) {
            Toast.makeText(
                this,
                "La cuenta principal no se edita desde este apartado",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(24, 12, 24, 12)

        val name = EditText(this)
        name.setText(user.optString("name"))
        name.hint = "Nombre"
        layout.addView(name)

        val username = EditText(this)
        username.setText(user.optString("username"))
        username.hint = "Usuario"
        layout.addView(username)

        val password = EditText(this)
        password.setText(user.optString("password"))
        password.hint = "Contraseña"
        layout.addView(password)

        val active = CheckBox(this)
        active.text = "Usuario activo"
        active.isChecked = user.optBoolean("active", true)
        layout.addView(active)

        val permissionChecks = LinkedHashMap<String, CheckBox>()
        val permissionOptions = listOf(
            "INVENTORY" to "Inventario",
            "SALES" to "Punto de venta",
            "MY_SALES" to "Mis ventas y comisiones",
            "FINANCE" to "Costos, gastos, inversiones y ganancias",
            "REPORTS" to "Informes"
        )

        val oldPermissions = user.optJSONArray("permissions") ?: JSONArray()

        addText(layout, "Módulos autorizados:")

        for ((key, label) in permissionOptions) {
            val check = CheckBox(this)
            check.text = label

            for (j in 0 until oldPermissions.length()) {
                if (oldPermissions.optString(j) == key) {
                    check.isChecked = true
                }
            }

            permissionChecks[key] = check
            layout.addView(check)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Editar trabajador")
            .setView(layout)
            .setPositiveButton("Guardar", null)
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                val u = username.text.toString().trim()
                val p = password.text.toString()

                if (n.isBlank() || u.isBlank() || p.isBlank()) {
                    Toast.makeText(
                        this,
                        "Completa todos los datos",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                if (usernameExists(u, index)) {
                    Toast.makeText(
                        this,
                        "Ese usuario ya existe",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                val permissions = JSONArray()
                for ((key, check) in permissionChecks) {
                    if (check.isChecked) permissions.put(key)
                }

                user.put("name", n)
                user.put("username", u)
                user.put("password", p)
                user.put("active", active.isChecked)
                user.put("permissions", permissions)

                saveData()
                logAction("Edición de trabajador", u)
                dialog.dismiss()
                showWorkers()
            }
        }

        dialog.show()
    }

    private fun showDelegation() {
        val eligible = ArrayList<Int>()

        for (i in 0 until users.length()) {
            val user = users.optJSONObject(i) ?: continue
            if (
                user.optString("role") == workerRole &&
                user.optBoolean("active", true)
            ) eligible.add(i)
        }

        if (eligible.isEmpty()) {
            AlertDialog.Builder(this)
                .setMessage("No hay trabajadores activos para delegar.")
                .setPositiveButton("Aceptar", null)
                .show()
            return
        }

        val names = eligible.map {
            users.optJSONObject(it)?.optString("name") ?: "Trabajador"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Seleccionar persona delegada")
            .setItems(names) { _, which ->
                val index = eligible[which]
                configureDelegation(index)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun configureDelegation(index: Int) {
        val user = users.optJSONObject(index) ?: return

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(24, 12, 24, 12)

        val hours = EditText(this)
        hours.hint = "Duración en horas"
        hours.inputType = InputType.TYPE_CLASS_NUMBER
        layout.addView(hours)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Delegación temporal")
            .setMessage(
                "La delegación permitirá gestionar funciones administrativas durante el tiempo indicado. No sustituye la protección de la cuenta principal."
            )
            .setView(layout)
            .setPositiveButton("Activar", null)
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val duration = hours.text.toString().toIntOrNull()

                if (duration == null || duration <= 0) {
                    Toast.makeText(
                        this,
                        "Introduce una duración válida",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                user.put("delegated", true)
                user.put("delegationStart", System.currentTimeMillis())
                user.put(
                    "delegationEnd",
                    System.currentTimeMillis() + duration * 60L * 60L * 1000L
                )

                val permissions = user.optJSONArray("permissions") ?: JSONArray()
                val updated = JSONArray()

                for (i in 0 until permissions.length()) {
                    updated.put(permissions.optString(i))
                }

                if (!updated.toString().contains("\"FINANCE\"")) {
                    updated.put("FINANCE")
                }
                if (!updated.toString().contains("\"REPORTS\"")) {
                    updated.put("REPORTS")
                }

                user.put("permissions", updated)
                saveData()
                logAction(
                    "Delegación temporal activada",
                    user.optString("username")
                )
                dialog.dismiss()
                showWorkers()
            }
        }

        dialog.show()
    }

    private fun showInventory() {
        currentScreen = "Inventario"
        val root = baseScreen("Inventario y productos")

        val content = root.getChildAt(1) as ScrollView
        val panel = content.getChildAt(0) as LinearLayout

        addButton(panel, "Añadir producto") {
            addProduct()
        }

        addButton(panel, "Buscar producto") {
            searchProduct()
        }

        addText(panel, "Productos registrados:")

        for (i in 0 until products.length()) {
            val product = products.optJSONObject(i) ?: continue
            val name = product.optString("name")
            val code = product.optString("code")
            val stock = product.optInt("stock")
            val price = product.optDouble("price")

            addButton(
                panel,
                "$name | Código: $code | Existencia: $stock | Precio: ${money(price)}"
            ) {
                productDetails(i)
            }
        }

        addButton(panel, "Volver") { showHome() }
        setContentView(root)
    }

    private fun addProduct() {
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(24, 12, 24, 12)

        val name = EditText(this)
        name.hint = "Nombre del producto"
        layout.addView(name)

        val code = EditText(this)
        code.hint = "Código del producto"
        layout.addView(code)

        val categoryNames = ArrayList<String>()
        for (i in 0 until categories.length()) {
            categoryNames.add(
                categories.optJSONObject(i)?.optString("name") ?: ""
            )
        }

        val category = Spinner(this)
        category.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            categoryNames
        )
        layout.addView(category)

        val price = EditText(this)
        price.hint = "Precio de venta"
        price.inputType =
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        layout.addView(price)

        val stock = EditText(this)
        stock.hint = "Cantidad inicial"
        stock.inputType = InputType.TYPE_CLASS_NUMBER
        layout.addView(stock)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Nuevo producto")
            .setView(layout)
            .setPositiveButton("Guardar", null)
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                val c = code.text.toString().trim()
                val p = price.text.toString().toDoubleOrNull()
                val s = stock.text.toString().toIntOrNull()

                if (n.isBlank() || c.isBlank() || p == null || s == null) {
                    Toast.makeText(
                        this,
                        "Revisa los datos del producto",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                val product = JSONObject()
                product.put("id", UUID.randomUUID().toString())
                product.put("name", n)
                product.put("code", c)
                product.put(
                    "category",
                    category.selectedItem?.toString() ?: "Otros"
                )
                product.put("price", p)
                product.put("stock", s)
                product.put("cost", 0.0)
                product.put("created", now())

                products.put(product)
                saveData()
                logAction("Producto creado", n)
                dialog.dismiss()
                showInventory()
            }
        }

        dialog.show()
    }

    private fun searchProduct() {
        val input = EditText(this)
        input.hint = "Nombre o código"

        AlertDialog.Builder(this)
            .setTitle("Buscar producto")
            .setView(input)
            .setPositiveButton("Buscar") { _, _ ->
                val query = input.text.toString().trim()
                val matches = ArrayList<Int>()

                for (i in 0 until products.length()) {
                    val p = products.optJSONObject(i) ?: continue
                    if (
                        p.optString("name").contains(query, true) ||
                        p.optString("code").contains(query, true)
                    ) matches.add(i)
                }

                if (matches.isEmpty()) {
                    Toast.makeText(
                        this,
                        "No se encontraron productos",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    val labels = matches.map {
                        val p = products.optJSONObject(it)!!
                        "${p.optString("name")} (${p.optString("code")})"
                    }.toTypedArray()

                    AlertDialog.Builder(this)
                        .setTitle("Resultados")
                        .setItems(labels) { _, which ->
                            productDetails(matches[which])
                        }
                        .setPositiveButton("Cerrar", null)
                        .show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun productDetails(index: Int) {
        val product = products.optJSONObject(index) ?: return
        selectedProduct = index

        val message = buildString {
            append("Nombre: ${product.optString("name")}\n")
            append("Código: ${product.optString("code")}\n")
            append("Categoría: ${product.optString("category")}\n")
            append("Existencia: ${product.optInt("stock")}\n")
            append("Precio: ${money(product.optDouble("price"))}\n")

            if (currentUser.optString("role") == adminRole ||
                hasPermission("FINANCE")
            ) {
                append("Costo: ${money(product.optDouble("cost"))}\n")
            }
        }

        val options = arrayOf(
            "Ajustar existencia",
            "Editar producto",
            "Eliminar producto"
        )

        AlertDialog.Builder(this)
            .setTitle(product.optString("name"))
            .setMessage(message)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> adjustStock(index)
                    1 -> editProduct(index)
                    2 -> deleteProduct(index)
                }
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun adjustStock(index: Int) {
        val product = products.optJSONObject(index) ?: run {
            showInventory()
            return
        }

        baseScreen("Ajustar existencia", product.optString("name"))

        val input = EditText(this)
        input.hint = "Nueva cantidad"
        input.inputType = InputType.TYPE_CLASS_NUMBER

        AlertDialog.Builder(this)
            .setTitle("Ajustar existencia")
            .setMessage("Existencia actual: ${product.optInt("stock")}")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                val amount = input.text.toString().toIntOrNull()

                if (amount == null || amount < 0) {
                    Toast.makeText(
                        this,
                        "Cantidad no válida",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setPositiveButton
                }

                val old = product.optInt("stock")
                product.put("stock", amount)

                val movement = JSONObject()
                movement.put("date", now())
                movement.put("product", product.optString("name"))
                movement.put("oldStock", old)
                movement.put("newStock", amount)
                movement.put("user", currentUser.optString("username"))
                movement.put("type", "Ajuste manual")

                movements.put(movement)
                saveData()
                logAction("Ajuste de existencia", product.optString("name"))
                showInventory()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun editProduct(index: Int) {
        val product = products.optJSONObject(index) ?: return

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(24, 12, 24, 12)

        val name = EditText(this)
        name.setText(product.optString("name"))
        name.hint = "Nombre"
        layout.addView(name)

        val code = EditText(this)
        code.setText(product.optString("code"))
        code.hint = "Código"
        layout.addView(code)

        val price = EditText(this)
        price.setText(product.optDouble("price").toString())
        price.hint = "Precio"
        price.inputType =
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        layout.addView(price)

        val stock = EditText(this)
        stock.setText(product.optInt("stock").toString())
        stock.hint = "Existencia"
        stock.inputType = InputType.TYPE_CLASS_NUMBER
        layout.addView(stock)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Editar producto")
            .setView(layout)
            .setPositiveButton("Guardar", null)
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                val c = code.text.toString().trim()
                val p = price.text.toString().toDoubleOrNull()
                val s = stock.text.toString().toIntOrNull()

                if (n.isBlank() || c.isBlank() || p == null || s == null || s < 0) {
                    Toast.makeText(
                        this,
                        "Datos no válidos",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                product.put("name", n)
                product.put("code", c)
                product.put("price", p)
                product.put("stock", s)

                saveData()
                logAction("Producto editado", n)
                dialog.dismiss()
                showInventory()
            }
        }

        dialog.show()
    }

    private fun deleteProduct(index: Int) {
        val product = products.optJSONObject(index) ?: return

        AlertDialog.Builder(this)
            .setTitle("Eliminar producto")
            .setMessage("¿Deseas eliminar ${product.optString("name")}?")
            .setPositiveButton("Eliminar") { _, _ ->
                val updated = JSONArray()
                for (i in 0 until products.length()) {
                    if (i != index) updated.put(products.optJSONObject(i))
                }

                replaceArray(products, updated)
                saveData()
                logAction("Producto eliminado", product.optString("name"))
                showInventory()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun replaceArray(target: JSONArray, source: JSONArray) {
        while (target.length() > 0) {
            target.remove(target.length() - 1)
        }

        for (i in 0 until source.length()) {
            target.put(source.opt(i))
        }
    }

    private fun showStockEntries() {
        currentScreen = "Entradas de mercancía"
        val root = baseScreen("Entradas de mercancía y pacas")

        val content = root.getChildAt(1) as ScrollView
        val panel = content.getChildAt(0) as LinearLayout

        addButton(panel, "Registrar entrada") {
            registerStockEntry()
        }

        addText(panel, "Historial de movimientos:")

        for (i in 0 until movements.length()) {
            val movement = movements.optJSONObject(i) ?: continue
            addText(
                panel,
                "${movement.optString("date")} - " +
                    "${movement.optString("type")} - " +
                    "${movement.optString("product")}"
            )
        }

        addButton(panel, "Volver") { showHome() }
        setContentView(root)
    }

    private fun registerStockEntry() {
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(24, 12, 24, 12)

        val productNames = ArrayList<String>()
        for (i in 0 until products.length()) {
            productNames.add(
                products.optJSONObject(i)?.optString("name") ?: ""
            )
        }

        if (productNames.isEmpty()) {
            Toast.makeText(
                this,
                "Primero debes crear productos",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val productSpinner = Spinner(this)
        productSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            productNames
        )
        layout.addView(productSpinner)

        val quantity = EditText(this)
        quantity.hint = "Cantidad recibida"
        quantity.inputType = InputType.TYPE_CLASS_NUMBER
        layout.addView(quantity)

        val totalCost = EditText(this)
        totalCost.hint = "Costo total de esta entrada"
        totalCost.inputType =
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        layout.addView(totalCost)

        val lot = EditText(this)
        lot.hint = "Nombre o número de lote / paca"
        layout.addView(lot)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Registrar entrada")
            .setView(layout)
            .setPositiveButton("Guardar", null)
            .setNegativeButton("Cancelar", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val q = quantity.text.toString().toIntOrNull()
                val cost = totalCost.text.toString().toDoubleOrNull()

                if (q == null || q <= 0 || cost == null || cost < 0) {
                    Toast.makeText(
                        this,
                        "Cantidad o costo no válido",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }

                val index = productSpinner.selectedItemPosition
                val product = products.optJSONObject(index) ?: return@setOnClickListener

                val oldStock = product.optInt("stock")
                val oldCost = product.optDouble("cost")
                val newStock = oldStock + q

                val weightedCost = if (newStock > 0) {
                    ((oldStock * oldCost) + cost) / newStock
                } else {
                    0.0
                }

                product.put("stock", newStock)
                product.put("cost", weightedCost)

                val movement = JSONObject()
                movement.put("date", now())
                movement.put("type", "Entrada de mercancía")
                movement.put("product", product.optString("name"))
                movement.put("quantity", q)
                movement.put("totalCost", cost)
                movement.put("unitCost", cost / q)
                movement.put("lot", lot.text.toString().trim())
                movement.put("user", currentUser.optString("username"))

                movements.put(movement)
                saveData()
                logAction("Entrada de mercancía", product.optString("name"))

                dialog.dismiss()
                showStockEntries()
            }
        }

        dialog.show()
    }

    private fun showCategories() {
        currentScreen = "Categorías"
        val root = baseScreen("Categorías de productos")

        val content = root.getChildAt(1) as ScrollView
        val panel = content.getChildAt(0) as LinearLayout

        addButton(panel, "Crear categoría personalizada") {
            createCategory()
        }

        for (i in 0 until categories.length()) {
            val category = categories.optJSONObject(i) ?: continue
            val name = category.optString("name")
            val custom = category.optBoolean("custom", false)

            addButton(
                panel,
                "$name ${if (custom) "(Personalizada)" else ""}"
            ) {
                if (custom) {
                    AlertDialog.Builder(this)
                        .setTitle(name)
                        .setItems(arrayOf("Renombrar", "Eliminar")) { _, which ->
                            if (which == 0) renameCategory(i)
                            else deleteCategory(i)
                        }
                        .setNegativeButton("Cancelar", null)
                        .show()
                }
            }
        }

        addButton(panel, "Volver") { showHome() }
        setContentView(root)
    }

    private fun createCategory() {
        val input = EditText(this)
        input.hint = "Nombre de la categoría"

        AlertDialog.Builder(this)
            .setTitle("Nueva categoría")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                val name = input.text.toString().trim()

                if (name.isBlank()) return@setPositiveButton

                for (i in 0 until categories.length()) {
                    if (
                        categories.optJSONObject(i)
                            ?.optString("name")
                            .equals(name, true)
                    ) {
                        Toast.makeText(
                            this,
                            "Esa categoría ya existe",
                            Toast.LENGTH_LONG
                        ).show()
                        return@setPositiveButton
                    }
                }

                categories.put(
                    JSONObject()
                        .put("name", name)
                        .put("custom", true)
                )

                saveData()
                logAction("Categoría creada", name)
                showCategories()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun renameCategory(index: Int) {
        val category = categories.optJSONObject(index) ?: return
        val input = EditText(this)
        input.setText(category.optString("name"))

        AlertDialog.Builder(this)
            .setTitle("Renombrar categoría")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) return@setPositiveButton

                category.put("name", name)
                saveData()
                logAction("Categoría renombrada", name)
                showCategories()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun deleteCategory(index: Int) {
        val category = categories.optJSONObject(index) ?: return

        AlertDialog.Builder(this)
            .setTitle("Eliminar categoría")
            .setMessage("¿Eliminar ${category.optString("name")}?")
            .setPositiveButton("Eliminar") { _, _ ->
                val updated = JSONArray()
                for (i in 0 until categories.length()) {
                    if (i != index) updated.put(categories.optJSONObject(i))
                }

                replaceArray(categories, updated)
                saveData()
                logAction("Categoría eliminada", category.optString("name"))
                showCategories()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showAccessLog() {
        currentScreen = "Registro de accesos"
        val root = baseScreen("Registro de accesos y acciones")

        val content = root.getChildAt(1) as ScrollView
        val panel = content.getChildAt(0) as LinearLayout

        for (i in accessLog.length() - 1 downTo 0) {
            val entry = accessLog.optJSONObject(i) ?: continue
            addText(
                panel,
                "${entry.optString("date")}\n" +
                    "Usuario: ${entry.optString("user")}\n" +
                    "Acción: ${entry.optString("action")}\n" +
                    "Detalles: ${entry.optString("details")}",
                14f
            )
        }

        addButton(panel, "Volver") { showHome() }
        setContentView(root)
    }

    private fun money(value: Double): String {
        return NumberFormat.getCurrencyInstance(Locale.US).format(value)
    }
}
