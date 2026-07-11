package app.familyirth.ui

import android.os.Bundle
import android.view.MenuItem
import android.widget.RadioGroup
import androidx.appcompat.widget.SwitchCompat
import app.familygem.BaseActivity
import app.familygem.Global
import app.familygem.R
import app.familygem.databinding.InheritanceSettingsActivityBinding

class InheritanceSettingsActivity : BaseActivity(R.string.inheritance_settings) {

    private lateinit var binding: InheritanceSettingsActivityBinding
    private var maySave = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = InheritanceSettingsActivityBinding.inflate(layoutInflater)
        setContent(binding.root)

        val simplified = binding.inheritanceSettingsSimplified
        simplified.isChecked = Global.settings.inheritanceSimplified
        simplified.setOnCheckedChangeListener { _, _ ->
            maySave = true
        }

        val group = binding.inheritanceSettingsMadhhabGroup
        val currentMadhhab = Global.settings.inheritanceMadhhab
        val currentId = when (currentMadhhab) {
            "joumhour" -> R.id.madhhab_joumhour
            "hanafi" -> R.id.madhhab_hanafi
            "maliki" -> R.id.madhhab_maliki
            "chafi3i" -> R.id.madhhab_chafi3i
            "hanbali" -> R.id.madhhab_hanbali
            else -> R.id.madhhab_joumhour
        }
        group.check(currentId)
        group.setOnCheckedChangeListener { _, _ ->
            maySave = true
        }
    }

    override fun onPause() {
        super.onPause()
        if (maySave) {
            Global.settings.inheritanceSimplified = binding.inheritanceSettingsSimplified.isChecked
            val selectedId = binding.inheritanceSettingsMadhhabGroup.checkedRadioButtonId
            Global.settings.inheritanceMadhhab = when (selectedId) {
                R.id.madhhab_joumhour -> "joumhour"
                R.id.madhhab_hanafi -> "hanafi"
                R.id.madhhab_maliki -> "maliki"
                R.id.madhhab_chafi3i -> "chafi3i"
                R.id.madhhab_hanbali -> "hanbali"
                else -> "joumhour"
            }
            Global.settings.save()
            Global.edited = true
            maySave = false
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
