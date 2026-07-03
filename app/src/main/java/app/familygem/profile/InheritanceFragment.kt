package app.familygem.profile

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import app.familygem.Global
import app.familygem.Memory
import app.familygem.R
import app.familygem.U
import app.familyirth.engine.InheritanceCalculator
import org.folg.gedcom.model.Person
import java.util.Locale

class InheritanceFragment : BaseFragment() {

    private var estateAmount: Double = 100.0

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val view = inflater.inflate(R.layout.profile_inheritance_fragment, container, false)
        createContent(view)
        return view
    }

    override fun createContent() {
        view?.let { createContent(it) }
    }

    private fun createContent(view: View) {
        val table = view.findViewById<TableLayout>(R.id.inheritance_table) ?: return
        table.removeAllViews()

        val person = Memory.getLeaderObject() as? Person ?: return
        val calculator = InheritanceCalculator(Global.gc)
        val result = try {
            calculator.calculate(person)
        } catch (e: Exception) {
            null
        } ?: return

        val simplified = Global.settings.inheritanceSimplified

        // Header Row
        val headerRow = TableRow(context)
        headerRow.setBackgroundColor(Color.parseColor("#E0E0E0"))
        
        addTextToRow(headerRow, getString(R.string.heir), true)
        
        if (!simplified) {
            addTextToRow(headerRow, getString(R.string.share), true)
            result.steps.forEach { step ->
                val stepName = when (step.type) {
                    InheritanceCalculator.StepType.ASL -> getString(R.string.masalah)
                    InheritanceCalculator.StepType.AWL -> getString(R.string.awl)
                    InheritanceCalculator.StepType.RADD -> getString(R.string.radd)
                    InheritanceCalculator.StepType.ASABAH -> getString(R.string.tashih)
                    InheritanceCalculator.StepType.TASHIH -> getString(R.string.tashih)
                }
                addTextToRow(headerRow, "$stepName\n(${step.base})", true)
            }
        }
        
        addTextToRow(headerRow, "Final\n(%)", true)
        
        // Estate Amount Input Header
        val amountHeader = EditText(context)
        amountHeader.setText(String.format(Locale.US, "%.0f", estateAmount))
        amountHeader.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        amountHeader.gravity = Gravity.CENTER
        amountHeader.setTypeface(null, Typeface.BOLD)
        amountHeader.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                estateAmount = s.toString().toDoubleOrNull() ?: 0.0
                updateAmounts(table)
            }
        })
        headerRow.addView(amountHeader)
        
        table.addView(headerRow)

        // Heir Rows
        result.heirs.forEach { heirShare ->
            val row = TableRow(context)
            
            // Group visual
            if (heirShare.groupId != -1) {
                val groupColors = arrayOf("#F9F9F9", "#F2F2F2", "#EBEBEB")
                row.setBackgroundColor(Color.parseColor(groupColors[heirShare.groupId % groupColors.size]))
            }
            
            // Name & Role
            val roleResId = when (heirShare.role) {
                InheritanceCalculator.HeirRole.HUSBAND -> R.string.heir_husband
                InheritanceCalculator.HeirRole.WIFE -> R.string.heir_wife
                InheritanceCalculator.HeirRole.FATHER -> R.string.heir_father
                InheritanceCalculator.HeirRole.MOTHER -> R.string.heir_mother
                InheritanceCalculator.HeirRole.SON -> R.string.heir_son
                InheritanceCalculator.HeirRole.DAUGHTER -> R.string.heir_daughter
                InheritanceCalculator.HeirRole.FULL_BROTHER -> R.string.heir_full_brother
                InheritanceCalculator.HeirRole.FULL_SISTER -> R.string.heir_full_sister
                InheritanceCalculator.HeirRole.CONSANGUINE_BROTHER -> R.string.heir_consanguine_brother
                InheritanceCalculator.HeirRole.CONSANGUINE_SISTER -> R.string.heir_consanguine_sister
                InheritanceCalculator.HeirRole.UTERINE_BROTHER -> R.string.heir_uterine_brother
                InheritanceCalculator.HeirRole.UTERINE_SISTER -> R.string.heir_uterine_sister
                InheritanceCalculator.HeirRole.DISTANT_RELATIVE -> R.string.heir_distant_relative
            }
            val heirName = "${U.properName(heirShare.person)}\n(${getString(roleResId)})"
            addTextToRow(row, heirName)

            if (!simplified) {
                // Share label
                var label = heirShare.label
                if (label == "Maḥjūb") label = getString(R.string.mahjub)
                if (label.contains("Residue") || label.contains("Reste")) {
                    label = label.replace("Residue", getString(R.string.residue)).replace("Reste", getString(R.string.residue))
                }
                addTextToRow(row, label)

                // Steps
                result.steps.forEach { step ->
                    val part = step.heirParts[heirShare.person] ?: 0L
                    addTextToRow(row, if (part > 0) part.toString() else "-")
                }
            }

            // Final %
            val percent = String.format(Locale.getDefault(), "%.1f%%", (heirShare.finalPart.toDouble() / heirShare.finalBase) * 100)
            addTextToRow(row, percent)

            // Final Amount
            val amountText = TextView(context)
            amountText.tag = heirShare
            amountText.gravity = Gravity.CENTER
            amountText.setPadding(20, 20, 20, 20)
            row.addView(amountText)

            table.addView(row)
        }
        updateAmounts(table)
    }

    private fun updateAmounts(table: TableLayout) {
        for (i in 1 until table.childCount) {
            val row = table.getChildAt(i) as? TableRow ?: continue
            val amountText = row.getChildAt(row.childCount - 1) as? TextView
            val heirShare = amountText?.tag as? InheritanceCalculator.HeirShare
            if (heirShare != null) {
                val value = (heirShare.finalPart.toDouble() / heirShare.finalBase) * estateAmount
                amountText.text = String.format(Locale.getDefault(), "%.2f €", value)
            }
        }
    }

    private fun addTextToRow(row: TableRow, text: String, isHeader: Boolean = false) {
        val tv = TextView(context)
        tv.text = text
        tv.setPadding(20, 20, 20, 20)
        tv.gravity = Gravity.CENTER
        if (isHeader) {
            tv.setTypeface(null, Typeface.BOLD)
        }
        row.addView(tv)
    }
}
