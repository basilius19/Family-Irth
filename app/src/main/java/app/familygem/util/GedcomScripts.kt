package app.familygem.util

import android.content.Context
import android.content.Intent
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import app.familygem.Global
import app.familygem.R
import app.familygem.main.MainActivity
import com.google.android.flexbox.FlexboxLayout
import org.folg.gedcom.model.Gedcom
import org.folg.gedcom.parser.JsonParser
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object GedcomScripts {

    var pendingModifiedGedcom: Gedcom? = null
    var pendingOriginalGedcom: Gedcom? = null

    fun showScriptsDialog(context: Context, treeId: Int, onFinished: (() -> Unit)? = null) {
        showGenericScriptDialog(context, treeId, onFinished)
    }

    private fun showGenericScriptDialog(context: Context, treeId: Int, onFinished: (() -> Unit)? = null) {
        var filterAttr: ScriptAttribute? = null
        var operator: ScriptOperator = ScriptOperator.EQUALS
        var filterVal: Any? = null
        var setAttr: ScriptAttribute = ScriptAttribute.STATE
        var setVal: Any = PersonState.DEAD

        fun updateDefaultFilterVal() {
            filterVal = when (filterAttr) {
                ScriptAttribute.STATE -> PersonState.DEAD
                ScriptAttribute.SEX -> "M"
                ScriptAttribute.AGE -> 30
                ScriptAttribute.RELIGION -> "Islam"
                ScriptAttribute.FREEDOM -> "Free"
                else -> null
            }
        }

        fun updateDefaultSetVal() {
            setVal = when (setAttr) {
                ScriptAttribute.STATE -> PersonState.DEAD
                ScriptAttribute.SEX -> "M"
                ScriptAttribute.AGE -> 30
                ScriptAttribute.RELIGION -> "Islam"
                ScriptAttribute.FREEDOM -> "Free"
            }
        }

        val flexbox = FlexboxLayout(context).apply {
            flexDirection = com.google.android.flexbox.FlexDirection.ROW
            flexWrap = com.google.android.flexbox.FlexWrap.WRAP
            val padding = (24 * context.resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }

        lateinit var refreshSentence: () -> Unit

        fun addText(text: String, isClickable: Boolean = false, onClick: ((View) -> Unit)? = null) {
            val tv = TextView(context).apply {
                this.text = text
                textSize = 18f
                setPadding(8, 8, 8, 8)
                if (isClickable) {
                    setTextColor(ContextCompat.getColor(context, R.color.accent))
                    setOnClickListener { onClick?.invoke(this) }
                    setBackgroundResource(android.R.drawable.list_selector_background)
                } else {
                    setTextColor(ContextCompat.getColor(context, R.color.text))
                }
                layoutParams = FlexboxLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            flexbox.addView(tv)
        }

        refreshSentence = {
            flexbox.removeAllViews()
            if (filterAttr == null) {
                addText("For")
                addText(getAttributeLabel(context, null), true) { view ->
                    showAttributeMenu(context, view, true) { attr ->
                        filterAttr = attr
                        updateDefaultFilterVal()
                        refreshSentence()
                    }
                }
                addText("people, set")
            } else {
                addText("If")
                addText(getAttributeLabel(context, filterAttr), true) { view ->
                    showAttributeMenu(context, view, true) { attr ->
                        filterAttr = attr
                        updateDefaultFilterVal()
                        refreshSentence()
                    }
                }
                addText(getOperatorLabel(context, operator), true) { view ->
                    showOperatorMenu(context, view, filterAttr == ScriptAttribute.AGE) { op ->
                        operator = op
                        refreshSentence()
                    }
                }
                addText(getValueLabel(context, filterAttr!!, filterVal), true) { view ->
                    showValueMenu(context, view, filterAttr!!) { v ->
                        filterVal = v
                        refreshSentence()
                    }
                }
                addText(", set")
            }

            addText(getAttributeLabel(context, setAttr), true) { view ->
                showAttributeMenu(context, view, false) { attr ->
                    if (attr != null) {
                        setAttr = attr
                        updateDefaultSetVal()
                        refreshSentence()
                    }
                }
            }
            addText("to")
            addText(getValueLabel(context, setAttr, setVal), true) { view ->
                showValueMenu(context, view, setAttr) { v ->
                    setVal = v
                    refreshSentence()
                }
            }
            addText(".")
        }

        refreshSentence()

        val builder = AlertDialog.Builder(context)
        builder.setTitle(app.familygem.R.string.scripts)
        builder.setView(flexbox as View)
        builder.setPositiveButton(android.R.string.ok) { _, _ ->
            GlobalScope.launch(IO) {
                val tree = Global.settings.getTree(treeId)
                if (tree != null && tree.backup) {
                    Global.backupViewModel.backupTree(tree)
                }

                if (treeId != Global.settings.openTree || Global.gc == null) {
                    TreeUtil.openGedcom(treeId, true)
                }

                val originalGedcom = Global.gc
                val modifiedGedcom = JsonParser().fromJson(JsonParser().toJson(originalGedcom))

                if (modifiedGedcom != null) {
                    val batchScript = BatchScript(filterAttr, operator, filterVal, setAttr, setVal)
                    batchScript.execute(modifiedGedcom)

                    withContext(Main) {
                        pendingOriginalGedcom = originalGedcom
                        pendingModifiedGedcom = modifiedGedcom

                        if (context is MainActivity) {
                            handlePendingScript(context)
                        } else {
                            val intent = Intent(context, MainActivity::class.java)
                            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                        }
                        onFinished?.invoke()
                    }
                }
            }
        }
        builder.setNegativeButton(app.familygem.R.string.cancel) { _, _ ->
            onFinished?.invoke()
        }
        builder.show()
    }

    fun handlePendingScript(activity: MainActivity) {
        val modified = pendingModifiedGedcom ?: return
        val original = pendingOriginalGedcom
        pendingModifiedGedcom = null
        pendingOriginalGedcom = null

        Global.gc = modified
        Global.gc.createIndexes()
        activity.refreshInterface()
        activity.showConfirmationBar(
            onConfirm = {
                TreeUtil.save(true)
                Toast.makeText(activity, app.familygem.R.string.done, Toast.LENGTH_SHORT).show()
            },
            onRevert = {
                Global.gc = original
                Global.gc?.createIndexes()
                activity.refreshInterface()
            }
        )
    }

    private fun getAttributeLabel(context: Context, attr: ScriptAttribute?): String {
        return when (attr) {
            null -> context.getString(app.familygem.R.string.all)
            ScriptAttribute.STATE -> context.getString(app.familygem.R.string.life_status)
            ScriptAttribute.SEX -> context.getString(app.familygem.R.string.sex)
            ScriptAttribute.AGE -> context.getString(app.familygem.R.string.age)
            ScriptAttribute.RELIGION -> context.getString(app.familygem.R.string.religion)
            ScriptAttribute.FREEDOM -> context.getString(app.familygem.R.string.freedom)
        }
    }

    private fun getOperatorLabel(context: Context, operator: ScriptOperator): String {
        return when (operator) {
            ScriptOperator.EQUALS -> context.getString(app.familygem.R.string.equals)
            ScriptOperator.GREATER_THAN -> context.getString(app.familygem.R.string.greater_than)
            ScriptOperator.SMALLER_THAN -> context.getString(app.familygem.R.string.smaller_than)
            ScriptOperator.NONE -> ""
        }
    }

    private fun getValueLabel(context: Context, attr: ScriptAttribute, value: Any?): String {
        if (value == null) return "???"
        return when (attr) {
            ScriptAttribute.STATE -> when (value) {
                PersonState.ALIVE -> context.getString(app.familygem.R.string.living)
                PersonState.DEAD -> context.getString(app.familygem.R.string.dead)
                PersonState.DISAPPEARED -> context.getString(app.familygem.R.string.disappeared)
                else -> value.toString()
            }
            ScriptAttribute.SEX -> when (value) {
                "M" -> context.getString(app.familygem.R.string.male)
                "F" -> context.getString(app.familygem.R.string.female)
                "U" -> context.getString(app.familygem.R.string.unknown)
                "H" -> context.getString(app.familygem.R.string.hermaphrodite)
                else -> value.toString()
            }
            ScriptAttribute.RELIGION -> when (value) {
                "Islam" -> context.getString(app.familygem.R.string.islam)
                "Christianity" -> context.getString(app.familygem.R.string.christianity)
                "Judaism" -> context.getString(app.familygem.R.string.judaism)
                "Other" -> context.getString(app.familygem.R.string.religion_other)
                else -> value.toString()
            }
            ScriptAttribute.FREEDOM -> when (value) {
                "Free" -> context.getString(app.familygem.R.string.free)
                "Slave" -> context.getString(app.familygem.R.string.slave)
                else -> value.toString()
            }
            ScriptAttribute.AGE -> value.toString()
        }
    }

    private fun showAttributeMenu(context: Context, anchor: View, includeAll: Boolean, onSelected: (ScriptAttribute?) -> Unit) {
        val popup = PopupMenu(context, anchor)
        if (includeAll) popup.menu.add(0, -1, 0, app.familygem.R.string.all)
        ScriptAttribute.entries.forEach { 
            popup.menu.add(0, it.ordinal, 0, getAttributeLabel(context, it))
        }
        popup.setOnMenuItemClickListener { item ->
            onSelected(if (item.itemId == -1) null else ScriptAttribute.entries[item.itemId])
            true
        }
        popup.show()
    }

    private fun showOperatorMenu(context: Context, anchor: View, isAge: Boolean, onSelected: (ScriptOperator) -> Unit) {
        val popup = PopupMenu(context, anchor)
        popup.menu.add(0, ScriptOperator.EQUALS.ordinal, 0, app.familygem.R.string.equals)
        if (isAge) {
            popup.menu.add(0, ScriptOperator.GREATER_THAN.ordinal, 0, app.familygem.R.string.greater_than)
            popup.menu.add(0, ScriptOperator.SMALLER_THAN.ordinal, 0, app.familygem.R.string.smaller_than)
        }
        popup.setOnMenuItemClickListener { item ->
            onSelected(ScriptOperator.entries[item.itemId])
            true
        }
        popup.show()
    }

    private fun showValueMenu(context: Context, anchor: View, attr: ScriptAttribute, onSelected: (Any) -> Unit) {
        when (attr) {
            ScriptAttribute.STATE -> {
                val popup = PopupMenu(context, anchor)
                PersonState.entries.forEach {
                    popup.menu.add(0, it.ordinal, 0, getValueLabel(context, attr, it))
                }
                popup.setOnMenuItemClickListener { item ->
                    onSelected(PersonState.entries[item.itemId])
                    true
                }
                popup.show()
            }
            ScriptAttribute.SEX -> {
                val popup = PopupMenu(context, anchor)
                val values = arrayOf("M", "F", "U", "H")
                values.forEachIndexed { i, v ->
                    popup.menu.add(0, i, 0, getValueLabel(context, attr, v))
                }
                popup.setOnMenuItemClickListener { item ->
                    onSelected(values[item.itemId])
                    true
                }
                popup.show()
            }
            ScriptAttribute.RELIGION -> {
                val popup = PopupMenu(context, anchor)
                val values = arrayOf("Islam", "Christianity", "Judaism", "Other")
                values.forEachIndexed { i, v ->
                    popup.menu.add(0, i, 0, getValueLabel(context, attr, v))
                }
                popup.setOnMenuItemClickListener { item ->
                    onSelected(values[item.itemId])
                    true
                }
                popup.show()
            }
            ScriptAttribute.FREEDOM -> {
                val popup = PopupMenu(context, anchor)
                val values = arrayOf("Free", "Slave")
                values.forEachIndexed { i, v ->
                    popup.menu.add(0, i, 0, getValueLabel(context, attr, v))
                }
                popup.setOnMenuItemClickListener { item ->
                    onSelected(values[item.itemId])
                    true
                }
                popup.show()
            }
            ScriptAttribute.AGE -> {
                val input = EditText(context)
                input.inputType = InputType.TYPE_CLASS_NUMBER
                AlertDialog.Builder(context)
                    .setTitle(R.string.age)
                    .setView(input)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        onSelected(input.text.toString().toIntOrNull() ?: 30)
                    }
                    .show()
            }
        }
    }
}
