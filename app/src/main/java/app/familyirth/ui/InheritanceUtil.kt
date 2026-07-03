package app.familyirth.ui

import android.content.Context
import android.content.DialogInterface
import androidx.appcompat.app.AlertDialog
import app.familygem.Global
import app.familygem.R

object InheritanceUtil {
    fun showSettingsDialog(context: Context, onSettingChanged: () -> Unit) {
        val options = arrayOf(
            context.getString(R.string.mode_simplified),
            context.getString(R.string.mode_full)
        )
        val current = if (Global.settings.inheritanceSimplified) 0 else 1

        AlertDialog.Builder(context)
            .setTitle(R.string.inheritance_settings)
            .setSingleChoiceItems(options, current) { dialog: DialogInterface, which: Int ->
                Global.settings.inheritanceSimplified = (which == 0)
                Global.settings.save()
                onSettingChanged()
                dialog.dismiss()
            }
            .show()
    }
}
