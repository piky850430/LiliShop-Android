
package com.lilishop.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Typeface
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

class MainActivity : Activity() {

    private val prefs by lazy {
        getSharedPreferences("lili_shop_local", MODE_PRIVATE)
    }

    private lateinit var list: LinearLayout
    private lateinit var nameInput: EditText
    private lateinit var categoryInput: Spinner
    private lateinit var conditionInput: Spinner
    private lateinit var costInput: EditText
    private lateinit var markupInput: EditText
    private lateinit var pricePreview: TextView

    private val categories = listOf(
        "Hombre", "Mujer", "Niños", "Ropa nueva",
        "Segunda mano", "Belleza", "Accesorios",
        "Perfumería", "Zapatos", "Regalos",
        "Hogar", "Otros"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    private fun render() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 24)
            setBackgroundColor(0xFFFFF8FB.toInt())
        }

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val title = TextView(this).apply {
            text = "Lili Shop"
            textSize = 30f
            setTextColor(0xFF9C174F.toInt())
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "Inventario y precios · Prototipo 0.1"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 18)
        }

        content.addView(title)
        content.addView(subtitle)
        content.addView(section("Registrar producto"))

        nameInput = field("Descripción del producto")
        content.addView(nameInput)

        categoryInput = spinner(categories)
        content.addView(label("Categoría"))
        content.addView(categoryInput)

        conditionInput = spinner(listOf("Nuevo", "Segunda mano"))
        content.addView(label("Estado"))
        content.addView(conditionInput)

        costInput = field("Costo unitario en USD", true)
        content.addView(costInput)

        markupInput = field("Recargo (%)", true).apply {
            setText("50")
        }
        content.addView(markupInput)

        pricePreview = TextView(this).apply {
            textSize = 18f
            setTextColor(0xFF7A1642.toInt())
            setPadding(0, 12, 0, 12)
        }
        content.addView(pricePreview)

        content.addView(button("Calcular precio") {
            updatePreview()
        })

        content.addView(button("Guardar producto") {
            saveProduct()
        })

        content.addView(section("Productos guardados"))

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(list)

        content.addView(TextView(this).apply {
            text = "Los datos de esta versión se guardan únicamente en este teléfono. No hay sincronización entre dispositivos todavía."
            textSize = 12f
            setTextColor(0xFF7A6570.toInt())
            setPadding(0, 24, 0, 4)
        })

        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)

        updatePreview()
        refreshProducts()
    }

    private fun field(
        hintText: String,
        decimal: Boolean = false
    ) = EditText(this).apply {
        hint = hintText
        textSize = 16f
        setSingleLine(true)

        if (decimal) {
            inputType =
                android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        }

        setPadding(14, 10, 14, 10)
    }

    private fun label(s: String) = TextView(this).apply {
        text = s
        textSize = 13f
        setPadding(2, 8, 0, 2)
        setTextColor(0xFF59434E.toInt())
    }

    private fun spinner(items: List<String>) = Spinner(this).apply {
        adapter = ArrayAdapter(
            this@MainActivity,
            android.R.layout.simple_spinner_dropdown_item,
            items
        )
    }

    private fun section(s: String) = TextView(this).apply {
        text = s
        textSize = 20f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFF9C174F.toInt())
        setPadding(0, 18, 0, 8)
    }

    private fun button(
        s: String,
        action: () -> Unit
    ) = Button(this).apply {
        text = s
        isAllCaps = false
        setOnClickListener {
            action()
        }
    }

    private fun values(): Pair<Double, Double> {
        val cost = costInput.text.toString()
            .trim().replace(',', '.').toDoubleOrNull() ?: 0.0

        val markup = markupInput.text.toString()
            .trim().replace(',', '.').toDoubleOrNull() ?: 0.0

        return cost to markup
    }

    private fun updatePreview() {
        val (cost, markup) = values()
        val price = cost * (1.0 + markup / 100.0)
        pricePreview.text = "Precio calculado: ${money(price)} USD"
    }

    private fun money(v: Double) =
        NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }.format(v)

    private fun saveProduct() {
        val name = nameInput.text.toString().trim()
        val (cost, markup) = values()

        if (name.isBlank()) {
            toast("Escribe la descripción del producto.")
            return
        }

        if (cost < 0 || markup < 0) {
            toast("El costo y el recargo no pueden ser negativos.")
            return
        }

        val arr = readProducts()

        val item = JSONObject().apply {
            put("name", name)
            put("category", categoryInput.selectedItem.toString())
            put("condition", conditionInput.selectedItem.toString())
            put("cost", cost)
            put("markup", markup)
            put("price", cost * (1.0 + markup / 100.0))
            put("createdAt", System.currentTimeMillis())
        }

        arr.put(item)
        prefs.edit().putString("products", arr.toString()).apply()

        nameInput.setText("")
        costInput.setText("")

        toast("Producto guardado en este teléfono.")
        refreshProducts()
    }

    private fun readProducts(): JSONArray =
        try {
            JSONArray(prefs.getString("products", "[]"))
        } catch (_: Exception) {
            JSONArray()
        }

    private fun refreshProducts() {
        list.removeAllViews()

        val arr = readProducts()

        if (arr.length() == 0) {
            list.addView(TextView(this).apply {
                text = "Todavía no hay productos."
                setPadding(0, 8, 0, 8)
            })
            return
        }

        for (i in arr.length() - 1 downTo 0) {
            val p = arr.optJSONObject(i) ?: continue

            val card = TextView(this).apply {
                text = "${p.optString("name")}\n" +
                    "${p.optString("category")} · ${p.optString("condition")}\n" +
                    "Costo: ${money(p.optDouble("cost"))} USD   |   " +
                    "Precio: ${money(p.optDouble("price"))} USD"

                textSize = 15f
                setTextColor(0xFF33242C.toInt())
                setPadding(14, 14, 14, 14)
                setBackgroundColor(0xFFF4E5EC.toInt())
            }

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            params.setMargins(0, 6, 0, 6)
            list.addView(card, params)
        }
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
