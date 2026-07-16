package app.familygem.profile

import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.StrikethroughSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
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
        
        hScrollView.setOnTouchListener { v, _ ->
            v.parent.requestDisallowInterceptTouchEvent(true)
            false
        }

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

        if (result.deceasedNotMuslim) {
            val tv = TextView(context)
            tv.text = getString(R.string.deceased_not_muslim)
            tv.setPadding(p, p, p, p)
            tv.setTextColor(Color.RED)
            layout.addView(tv)
            return
        }

        if (result.deceasedIsSlave) {
            val tv = TextView(context)
            tv.text = getString(R.string.deceased_is_slave)
            tv.setPadding(p, p, p, p)
            tv.setTextColor(Color.RED)
            layout.addView(tv)
            return
        }

        val simplified = Global.settings.inheritanceSimplified
        val aslStep = result.steps.find { it.type == InheritanceCalculator.StepType.ASL }
        val finalBase = result.heirs.firstOrNull()?.finalBase ?: 1L
        val masalahBaseForTashih = aslStep?.base ?: 1L
        val hasGroups = result.heirs.any { it.groupId != -1 }

        // Header Row
        val headerRow = TableRow(context)
        headerRow.setBackgroundColor(ContextCompat.getColor(context, R.color.table_header))
        
        val heirHeader = addTextToRowReturnView(headerRow, getString(R.string.heir), true)
        heirHeader.maxWidth = U.dpToPx(200f)
        
        if (!simplified) {
            addTextToRow(headerRow, getString(R.string.share), true)
            
            // Column 3: Al Masalah
            val aslStep = result.steps.find { it.type == InheritanceCalculator.StepType.ASL }
            val tashihStep = result.steps.find { it.type == InheritanceCalculator.StepType.TASHIH }
            
            val masalahBase = if (result.originalAsl > 0) result.originalAsl else (tashihStep?.originalBase ?: aslStep?.base ?: 1L)
            val isRadd = result.steps.any { it.type == InheritanceCalculator.StepType.RADD }

            val masalahHeaderText = if (result.baseAzawjiyah > 0) {
                "${getString(R.string.masalah)}\n$masalahBase + ${getString(R.string.radd)}"
            } else if (isRadd) {
                "${getString(R.string.masalah)}\n($masalahBase + ${getString(R.string.radd)})"
            } else if (aslStep != null && aslStep.originalBase > 0) {
                "${getString(R.string.masalah)}\n(${aslStep.originalBase} ${aslStep.base})"
            } else {
                "${getString(R.string.masalah)}\n($masalahBase)"
            }
            
            val masalahHeader: CharSequence = if (aslStep != null && aslStep.originalBase > 0 && result.baseAzawjiyah <= 0) {
                val ss = SpannableString(masalahHeaderText)
                val start = masalahHeaderText.indexOf(aslStep.originalBase.toString())
                val end = start + aslStep.originalBase.toString().length
                ss.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ss
            } else {
                masalahHeaderText
            }
            addTextToRow(headerRow, masalahHeader, true)

            if (result.baseAzawjiyah > 0) {
                addTextToRow(headerRow, "${getString(R.string.azawjiyah)}\n(${result.baseAzawjiyah})", true)
                
                val arradiyahHeaderText = "${getString(R.string.arradiyah)}\n(${result.baseArradiyahOriginal} ${result.baseArradiyah})"
                val arradiyahHeader: CharSequence = if (result.baseArradiyahOriginal != result.baseArradiyah && result.baseArradiyahOriginal > 0) {
                    val ss = SpannableString(arradiyahHeaderText)
                    val start = arradiyahHeaderText.indexOf(result.baseArradiyahOriginal.toString())
                    val end = start + result.baseArradiyahOriginal.toString().length
                    ss.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ss
                } else {
                    "${getString(R.string.arradiyah)}\n(${result.baseArradiyah})"
                }
                addTextToRow(headerRow, arradiyahHeader, true)

                addTextToRow(headerRow, "${getString(R.string.aljami3a)}\n(${aslStep?.base ?: 0})", true)
            }
            
            // Column 4: Tashih (Only if globalMultiplier > 1 or there are groups)
            if (finalBase > masalahBaseForTashih || hasGroups) {
                val text = if (finalBase > masalahBaseForTashih) {
                    "${getString(R.string.tashih)}\n($masalahBaseForTashih $finalBase)"
                } else {
                    "${getString(R.string.tashih)}\n($finalBase)"
                }
                val ss = SpannableString(text)
                if (finalBase > masalahBaseForTashih) {
                    val start = text.indexOf(masalahBaseForTashih.toString())
                    val end = start + masalahBaseForTashih.toString().length
                    ss.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                addTextToRow(headerRow, ss, true)
            }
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
                val groupColors = intArrayOf(
                    ContextCompat.getColor(context, R.color.table_group_1),
                    ContextCompat.getColor(context, R.color.table_group_2),
                    ContextCompat.getColor(context, R.color.table_group_3)
                )
                row.setBackgroundColor(groupColors[heirShare.groupId % groupColors.size])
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
                InheritanceCalculator.HeirRole.LIBERATOR -> R.string.liberator
            }
            val heirName = U.properName(heirShare.person)
            val roleName = "(${getString(roleResId)})"
            val fullHeirText = "$heirName\n$roleName"
            val nameTv = addTextToRowReturnView(row, fullHeirText, borderType = borderType)
            nameTv.maxWidth = U.dpToPx(200f)
            nameTv.maxLines = 2
            nameTv.ellipsize = TextUtils.TruncateAt.END
            nameTv.setOnClickListener {
                Toast.makeText(context, fullHeirText.replace("\n", " "), Toast.LENGTH_LONG).show()
            }

            var ratioText = ""
            if (heirShare.label.contains("(2:1)")) {
                ratioText = getString(R.string.ratio_2_1)
            }

            if (!simplified) {
                // Share label - Merged
                val cleanedLabel = heirShare.label.replace("(2:1)", "").trim()
                var label = when (cleanedLabel) {
                    "0" -> getString(R.string.mahjub)
                    "gharib" -> getString(R.string.gharib)
                    "reste" -> getString(R.string.asabah)
                    "1/3 residue" -> if (Locale.getDefault().language == "fr") "1/3 du reste" else "1/3 " + getString(R.string.residue).lowercase()
                    "ibn_mubarak" -> getString(R.string.ibn_mubarak)
                    "akh_mubarak" -> getString(R.string.akh_mubarak)
                    else -> {
                        if (cleanedLabel.endsWith(" + residue")) {
                            cleanedLabel.replace("residue", getString(R.string.residue).lowercase())
                        } else {
                            cleanedLabel
                        }
                    }
                }
                
                if (heirShare.groupId == -1) {
                    addTextToRow(row, label)
                } else {
                    addTextToRow(row, if (isMiddleInGroup) label else "", borderType = borderType)
                }

                // Column: Masalah (Original shares before Radd)
                val partInMasalah = heirShare.partInAslBeforeRadd
                val pInAsl = heirShare.partInAsl
                val isRaddHeir = heirShare.explanation.contains("fardan_wa_raddan") || heirShare.explanation.contains("spouse_fardan_wa_raddan")

                val masalahText = if (result.baseAzawjiyah > 0) {
                    if (partInMasalah > 0) partInMasalah.toString() else "-"
                } else if (isRaddHeir && pInAsl > partInMasalah && partInMasalah > 0) {
                    "$partInMasalah + ${pInAsl - partInMasalah} = $pInAsl"
                } else if (pInAsl > 0) {
                    pInAsl.toString()
                } else {
                    "-"
                }

                if (heirShare.groupId == -1) {
                    addTextToRow(row, masalahText)
                } else {
                    addTextToRow(row, if (isMiddleInGroup) masalahText else "", borderType = borderType)
                }

                if (result.baseAzawjiyah > 0) {
                    // Azawjiyah
                    val pAz = heirShare.partAzawjiyah
                    val isOthersGroup = heirShare.role != InheritanceCalculator.HeirRole.HUSBAND && heirShare.role != InheritanceCalculator.HeirRole.WIFE
                    
                    if (isOthersGroup) {
                        val others = result.heirs.filter { it.role != InheritanceCalculator.HeirRole.HUSBAND && it.role != InheritanceCalculator.HeirRole.WIFE && !it.label.equals("0") }
                        val firstOther = others.firstOrNull()
                        val lastOther = others.lastOrNull()
                        val middleOther = others[others.size / 2]
                        
                        val groupBorder = if (heirShare == firstOther) 1 else if (heirShare == lastOther) 2 else 3
                        val remBase = result.baseAzawjiyah - result.heirs.filter { it.role == InheritanceCalculator.HeirRole.HUSBAND || it.role == InheritanceCalculator.HeirRole.WIFE }.sumOf { kotlin.math.max(0L, it.partAzawjiyah) }
                        addTextToRow(row, if (heirShare == middleOther) remBase.toString() else "", borderType = groupBorder)
                    } else {
                        if (heirShare.groupId == -1) {
                            addTextToRow(row, if (pAz >= 0) pAz.toString() else "-")
                        } else {
                            addTextToRow(row, if (isMiddleInGroup && pAz >= 0) pAz.toString() else if (isMiddleInGroup) "-" else "", borderType = borderType)
                        }
                    }
                    
                    // Arradiyah
                    val pArr = heirShare.partArradiyah
                    if (heirShare.groupId == -1) {
                        addTextToRow(row, if (pArr >= 0) pArr.toString() else "-")
                    } else {
                        addTextToRow(row, if (isMiddleInGroup && pArr >= 0) pArr.toString() else if (isMiddleInGroup) "-" else "", borderType = borderType)
                    }
                    
                    // Al Jami3a
                    val pJ = heirShare.partInAsl
                    if (heirShare.groupId == -1) {
                        addTextToRow(row, if (pJ > 0) pJ.toString() else "-")
                    } else {
                        addTextToRow(row, if (isMiddleInGroup && pJ > 0) pJ.toString() else if (isMiddleInGroup) "-" else "", borderType = borderType)
                    }
                }

                // Column 4: Tashih (Individual)
                if (finalBase > masalahBaseForTashih || hasGroups) {
                    val partFinal = heirShare.finalPart
                    addTextToRow(row, if (partFinal > 0) partFinal.toString() else "-", borderType = 0)
                }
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
            var explanationText = ""
            if (explanationKey.isNotEmpty()) {
                val keys = explanationKey.split("|")
                explanationText = keys.joinToString("\n") { key ->
                    val text = getExplanationText(key)
                    if (key == "fardan_wa_raddan" || key == "spouse_fardan_wa_raddan") {
                        "+ ${getString(R.string.residue).lowercase()} $text"
                    } else {
                        text
                    }
                }
            }
            if (ratioText.isNotEmpty()) {
                explanationText = if (explanationText.isEmpty()) ratioText else "$explanationText\n$ratioText"
            }
            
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
            "excluded_by_religion" -> R.string.excluded_by_religion
            "excluded_by_slavery" -> R.string.excluded_by_slavery
            "excluded_by_adoption" -> R.string.excluded_by_adoption
            "excluded_by_foster" -> R.string.excluded_by_foster
            "excluded_by_milk" -> R.string.excluded_by_milk
            "excluded_by_zina" -> R.string.excluded_by_zina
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
            "liberator_explanation" -> R.string.liberator_explanation
            "liberator_agnate" -> R.string.liberator_agnate
            "fardan_wa_raddan", "spouse_fardan_wa_raddan" -> R.string.fardan_wa_raddan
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
