package app.familygem.profile

import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import androidx.core.graphics.toColorInt
import app.familygem.Global
import app.familygem.R
import app.familygem.U
import app.familyirth.engine.InheritanceCalculator
import java.util.Locale

class InheritanceFragment : BaseFragment() {

    private var estateAmount: Double = 100.0

    override fun createContent() {
        if (!prepareContent()) return
        
        val context = requireContext()
        
        // Use HorizontalScrollView for the table to allow side scrolling
        val hScrollView = HorizontalScrollView(context)
        hScrollView.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        
        val table = TableLayout(context)
        table.id = R.id.inheritance_table
        // Ensure no dividers between rows to allow seamless merging
        table.dividerDrawable = null
        table.showDividers = TableLayout.SHOW_DIVIDER_NONE
        
        val p = U.dpToPx(16f)
        table.setPadding(p, p, p, p)
        table.setBackgroundResource(R.drawable.table_frame)
        
        hScrollView.addView(table)
        layout.addView(hScrollView)
        
        // Add some space at the bottom to ensure the table isn't cut off and supports collapsing
        val bottomSpace = View(context)
        bottomSpace.layoutParams = ViewGroup.LayoutParams(1, U.dpToPx(100f))
        layout.addView(bottomSpace)

        val calculator = InheritanceCalculator(Global.gc)
        val result = try {
            calculator.calculate(person)
        } catch (_: Exception) {
            null
        } ?: return

        val simplified = Global.settings.inheritanceSimplified

        // Header Row
        val headerRow = TableRow(context)
        headerRow.setBackgroundColor("#E0E0E0".toColorInt())
        
        addTextToRow(headerRow, getString(R.string.heir), true)
        
        if (!simplified) {
            addTextToRow(headerRow, getString(R.string.share), true)
            
            // Column 3: Al Masalah
            val tashihStep = result.steps.find { it.type == InheritanceCalculator.StepType.TASHIH }
            val masalahBase = tashihStep?.originalBase ?: result.steps.lastOrNull { it.type != InheritanceCalculator.StepType.TASHIH }?.base ?: 1L
            addTextToRow(headerRow, "${getString(R.string.masalah)}\n($masalahBase)", true)
            
            // Column 4: Tashih
            val finalBase = result.heirs.firstOrNull()?.finalBase ?: 1L
            addTextToRow(headerRow, "${getString(R.string.tashih)}\n($finalBase)", true)
        }
        
        addTextToRow(headerRow, "Final\n(%)", true)
        
        // Estate Amount Input Header
        val amountHeaderContainer = LinearLayout(context)
        amountHeaderContainer.orientation = LinearLayout.HORIZONTAL
        amountHeaderContainer.gravity = Gravity.CENTER
        amountHeaderContainer.setBackgroundResource(R.drawable.table_cell_border)
        amountHeaderContainer.setPadding(20, 60, 20, 60)
        
        val amountHeader = EditText(context)
        amountHeader.setText(String.format(Locale.US, "%.0f", estateAmount))
        amountHeader.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        amountHeader.gravity = Gravity.CENTER
        amountHeader.setTypeface(null, Typeface.BOLD)
        amountHeader.background = null
        amountHeader.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                estateAmount = s.toString().toDoubleOrNull() ?: 0.0
                updateAmounts(table)
            }
        })
        amountHeaderContainer.addView(amountHeader)
        
        val euroLabel = TextView(context)
        euroLabel.text = " €"
        euroLabel.setTypeface(null, Typeface.BOLD)
        amountHeaderContainer.addView(euroLabel)
        
        headerRow.addView(amountHeaderContainer)
        
        addTextToRow(headerRow, getString(R.string.comments), true)
        
        table.addView(headerRow)

        // Heir Rows
        result.heirs.forEach { heirShare ->
            val row = TableRow(context)
            
            val groupHeirs = result.heirs.filter { it.groupId == heirShare.groupId && it.groupId != -1 }
            val indexInGroup = groupHeirs.indexOf(heirShare)
            val isMiddleInGroup = indexInGroup == groupHeirs.size / 2
            val isFirstInGroup = indexInGroup == 0
            val isLastInGroup = indexInGroup == groupHeirs.size - 1
            val borderType = if (heirShare.groupId == -1) 0 else (if (isFirstInGroup) 1 else if (isLastInGroup) 2 else 3)

            // Group visual colors
            if (heirShare.groupId != -1) {
                val groupColors = arrayOf("#F9F9F9", "#F2F2F2", "#EBEBEB")
                row.setBackgroundColor(groupColors[heirShare.groupId % groupColors.size].toColorInt())
            }
            
            // Name & Role - Merged
            val roleResId = when (heirShare.role) {
                InheritanceCalculator.HeirRole.HUSBAND -> R.string.heir_husband
                InheritanceCalculator.HeirRole.WIFE -> R.string.heir_wife
                InheritanceCalculator.HeirRole.FATHER -> R.string.heir_father
                InheritanceCalculator.HeirRole.MOTHER -> R.string.heir_mother
                InheritanceCalculator.HeirRole.SON -> R.string.heir_son
                InheritanceCalculator.HeirRole.DAUGHTER -> R.string.heir_daughter
                InheritanceCalculator.HeirRole.SON_DESCENDANT -> R.string.heir_son_descendant
                InheritanceCalculator.HeirRole.PATERNAL_GRANDFATHER -> R.string.heir_paternal_grandfather
                InheritanceCalculator.HeirRole.GRANDMOTHER -> R.string.heir_grandmother
                InheritanceCalculator.HeirRole.FULL_BROTHER -> R.string.heir_full_brother
                InheritanceCalculator.HeirRole.FULL_SISTER -> R.string.heir_full_sister
                InheritanceCalculator.HeirRole.CONSANGUINE_BROTHER -> R.string.heir_consanguine_brother
                InheritanceCalculator.HeirRole.CONSANGUINE_SISTER -> R.string.heir_consanguine_sister
                InheritanceCalculator.HeirRole.UTERINE_BROTHER -> R.string.heir_uterine_brother
                InheritanceCalculator.HeirRole.UTERINE_SISTER -> R.string.heir_uterine_sister
                InheritanceCalculator.HeirRole.BROTHER_DESCENDANT -> R.string.heir_brother_descendant
                InheritanceCalculator.HeirRole.PATERNAL_UNCLE -> R.string.heir_paternal_uncle
                InheritanceCalculator.HeirRole.PATERNAL_UNCLE_DESCENDANT -> R.string.heir_paternal_uncle_descendant
                InheritanceCalculator.HeirRole.DISTANT_RELATIVE -> R.string.heir_distant_relative
            }
            val heirName = "${U.properName(heirShare.person)}\n(${getString(roleResId)})"
            addTextToRow(row, heirName, borderType = borderType)

            if (!simplified) {
                // Share label - Merged
                var label = when (heirShare.label) {
                    "0" -> getString(R.string.mahjub)
                    "reste" -> getString(R.string.asabah)
                    "Fardan wa raddan" -> getString(R.string.fardan_wa_raddan)
                    "1/3 residue" -> if (Locale.getDefault().language == "fr") "1/3 du reste" else "1/3 " + getString(R.string.residue).lowercase()
                    "ibn_mubarak" -> getString(R.string.ibn_mubarak)
                    "akh_mubarak" -> getString(R.string.akh_mubarak)
                    else -> {
                        if (heirShare.label.endsWith(" + residue")) {
                            heirShare.label.replace("residue", getString(R.string.residue).lowercase())
                        } else {
                            heirShare.label
                        }
                    }
                }

                if (label.contains("(2:1)")) {
                    label = label.replace("(2:1)", "\n(${getString(R.string.ratio_2_1)})")
                }
                
                if (heirShare.groupId == -1) {
                    addTextToRow(row, label)
                } else {
                    addTextToRow(row, if (isMiddleInGroup) label else "", borderType = borderType)
                }

                // Column 3: Al Masalah (Merged)
                val partInAsl = heirShare.partInAsl
                if (heirShare.groupId == -1) {
                    addTextToRow(row, if (partInAsl > 0) partInAsl.toString() else "-")
                } else {
                    addTextToRow(row, if (isMiddleInGroup && partInAsl > 0) partInAsl.toString() else if (isMiddleInGroup) "-" else "", borderType = borderType)
                }

                // Column 4: Tashih (Individual)
                val partFinal = heirShare.finalPart
                addTextToRow(row, if (partFinal > 0) partFinal.toString() else "-", borderType = 0)
            }

            // After Tashih, everything is individual (separated by lines)
            val percent = String.format(Locale.getDefault(), "%.1f%%", (heirShare.finalPart.toDouble() / heirShare.finalBase) * 100)
            addTextToRow(row, percent)

            val value = (heirShare.finalPart.toDouble() / heirShare.finalBase) * estateAmount
            val amountTextStr = String.format(Locale.getDefault(), "%.2f €", value)
            val amountTv = addTextToRowReturnView(row, amountTextStr)
            amountTv.tag = heirShare

            // Explanation - Merged back for group as it's the same rule
            val explanationKey = heirShare.explanation
            val explanationText = if (explanationKey.isNotEmpty()) {
                getExplanationText(explanationKey)
            } else ""
            
            if (heirShare.groupId == -1) {
                addTextToRow(row, explanationText)
            } else {
                addTextToRow(row, if (isMiddleInGroup) explanationText else "", borderType = borderType)
            }

            table.addView(row)
        }
    }

    private fun getExplanationText(key: String): String {
        val resId = when (key) {
            "mahjub_by_son" -> R.string.mahjub_by_son
            "mahjub_by_father" -> R.string.mahjub_by_father
            "mahjub_by_male_descendant" -> R.string.mahjub_by_male_descendant
            "mahjub_by_full_brother" -> R.string.mahjub_by_full_brother
            "mahjub_by_stronger_heir" -> R.string.mahjub_by_stronger_heir
            "mahjub_by_descendants" -> R.string.mahjub_by_descendants
            "mahjub_by_ascendants_descendants" -> R.string.mahjub_by_ascendants_descendants
            "mahjub_by_exclusion_rules" -> R.string.mahjub_by_exclusion_rules
            "husband_with_children" -> R.string.husband_with_children
            "husband_no_children" -> R.string.husband_no_children
            "wife_with_children" -> R.string.wife_with_children
            "wife_no_children" -> R.string.wife_no_children
            "father_with_son" -> R.string.father_with_son
            "father_with_daughter" -> R.string.father_with_daughter
            "father_asabah" -> R.string.father_asabah
            "mother_1_6" -> R.string.mother_1_6
            "mother_1_3" -> R.string.mother_1_3
            "son_asabah" -> R.string.son_asabah
            "daughter_with_son" -> R.string.daughter_with_son
            "daughters_2_3" -> R.string.daughters_2_3
            "daughter_1_2" -> R.string.daughter_1_2
            "ibn_mubarak" -> R.string.ibn_mubarak
            "akh_mubarak" -> R.string.akh_mubarak
            else -> 0
        }
        return if (resId != 0) getString(resId) else key
    }

    private fun updateAmounts(table: TableLayout) {
        for (i in 1 until table.childCount) {
            val row = table.getChildAt(i) as? TableRow ?: continue
            for (j in 0 until row.childCount) {
                val view = row.getChildAt(j) as? TextView
                val heirShare = view?.tag as? InheritanceCalculator.HeirShare
                if (heirShare != null) {
                    val value = (heirShare.finalPart.toDouble() / heirShare.finalBase) * estateAmount
                    view.text = String.format(Locale.getDefault(), "%.2f €", value)
                }
            }
        }
    }

    private fun addTextToRow(row: TableRow, text: CharSequence, isHeader: Boolean = false, borderType: Int = 0) {
        addTextToRowReturnView(row, text, isHeader, borderType)
    }

    private fun addTextToRowReturnView(row: TableRow, text: CharSequence, isHeader: Boolean = false, borderType: Int = 0): TextView {
        val tv = TextView(context)
        tv.text = text
        tv.gravity = Gravity.CENTER
        if (isHeader) {
            tv.setTypeface(null, Typeface.BOLD)
            tv.setPadding(20, 60, 20, 60)
            tv.minHeight = U.dpToPx(64f)
        } else {
            tv.setPadding(20, 20, 20, 20)
        }
        
        val params = TableRow.LayoutParams(TableRow.LayoutParams.WRAP_CONTENT, TableRow.LayoutParams.MATCH_PARENT)
        tv.layoutParams = params
        
        when (borderType) {
            0 -> tv.setBackgroundResource(R.drawable.table_cell_border)
            1 -> tv.setBackgroundResource(R.drawable.table_cell_border_top)
            2 -> tv.setBackgroundResource(R.drawable.table_cell_border_bottom)
            3 -> tv.setBackgroundResource(R.drawable.table_cell_border_middle)
        }

        row.addView(tv)
        return tv
    }
}
