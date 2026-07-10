package app.familyirth.ui

import android.content.Context
import androidx.appcompat.app.AlertDialog
import app.familygem.Global
import app.familygem.R

object InheritanceUtil {
    fun showSettingsDialog(context: Context, onSettingChanged: () -> Unit) {
        val options = arrayOf(
            context.getString(R.string.display_mode) + ": " + 
                context.getString(if (Global.settings.inheritanceSimplified) R.string.mode_simplified else R.string.mode_full),
            context.getString(R.string.madhhab) + ": " + getMadhhabName(context, Global.settings.inheritanceMadhhab)
        )

        AlertDialog.Builder(context)
            .setTitle(R.string.inheritance_settings)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showModeDialog(context, onSettingChanged)
                    1 -> showMadhhabDialog(context, onSettingChanged)
                }
            }
            .setPositiveButton(R.string.done, null)
            .show()
    }

    private fun showModeDialog(context: Context, onSettingChanged: () -> Unit) {
        val options = arrayOf(
            context.getString(R.string.mode_simplified),
            context.getString(R.string.mode_full)
        )
        val current = if (Global.settings.inheritanceSimplified) 0 else 1

        AlertDialog.Builder(context)
            .setTitle(R.string.display_mode)
            .setSingleChoiceItems(options, current) { dialog, which ->
                Global.settings.inheritanceSimplified = (which == 0)
                Global.settings.save()
                onSettingChanged()
                dialog.dismiss()
                showSettingsDialog(context, onSettingChanged)
            }
            .show()
    }

    private fun showMadhhabDialog(context: Context, onSettingChanged: () -> Unit) {
        val madhhabs = arrayOf("joumhour", "hanafi", "maliki", "chafi3i", "hanbali")
        val options = madhhabs.map { getMadhhabName(context, it) }.toTypedArray()
        val current = madhhabs.indexOf(Global.settings.inheritanceMadhhab).let { if (it == -1) 0 else it }

        AlertDialog.Builder(context)
            .setTitle(R.string.madhhab)
            .setSingleChoiceItems(options, current) { dialog, which ->
                Global.settings.inheritanceMadhhab = madhhabs[which]
                Global.settings.save()
                onSettingChanged()
                dialog.dismiss()
                showSettingsDialog(context, onSettingChanged)
            }
            .show()
    }

    private fun getMadhhabName(context: Context, madhhab: String): String {
        return when (madhhab) {
            "joumhour" -> context.getString(R.string.madhhab_joumhour)
            "hanafi" -> context.getString(R.string.madhhab_hanafi)
            "maliki" -> context.getString(R.string.madhhab_maliki)
            "chafi3i" -> context.getString(R.string.madhhab_shafi)
            "hanbali" -> context.getString(R.string.madhhab_hanbali)
            else -> madhhab
        }
    }
}
