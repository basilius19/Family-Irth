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

        val showInheritance = binding.inheritanceSettingsShowInheritance
        showInheritance.isChecked = Global.settings.diagram.showInheritance
        showInheritance.setOnCheckedChangeListener { _, _ ->
            maySave = true
        }

        val displayIconBar = binding.inheritanceSettingsDisplayIconBar
        displayIconBar.isChecked = Global.settings.diagram.displayIconBar
        displayIconBar.setOnCheckedChangeListener { _, isChecked ->
            binding.inheritanceSettingsInteractiveIconBar.isEnabled = isChecked
            maySave = true
        }

        val interactiveIconBar = binding.inheritanceSettingsInteractiveIconBar
        interactiveIconBar.isChecked = Global.settings.diagram.interactiveIconBar
        interactiveIconBar.isEnabled = displayIconBar.isChecked
        interactiveIconBar.setOnCheckedChangeListener { _, _ ->
            maySave = true
        }

        val simplified = binding.inheritanceSettingsSimplified
        simplified.isChecked = Global.settings.inheritanceSimplified
        simplified.setOnCheckedChangeListener { _, _ ->
            maySave = true
        }

        val himariyya = binding.inheritanceSettingsHimariyya
        himariyya.isChecked = Global.settings.inheritanceHimariyya
        himariyya.setOnCheckedChangeListener { _, _ ->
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

        val omariyataynGroup = binding.inheritanceSettingsOmariyataynGroup
        val currentOmariyatayn = Global.settings.inheritanceOmariyatayn
        val currentOmariyataynId = when (currentOmariyatayn) {
            "joumhour" -> R.id.omariyatayn_omar
            "ibn_abbas" -> R.id.omariyatayn_ibn_abbas
            else -> R.id.omariyatayn_omar
        }
        omariyataynGroup.check(currentOmariyataynId)
        omariyataynGroup.setOnCheckedChangeListener { _, _ ->
            maySave = true
        }
    }

    override fun onPause() {
        super.onPause()
        if (maySave) {
            Global.settings.diagram.showInheritance = binding.inheritanceSettingsShowInheritance.isChecked
            Global.settings.diagram.displayIconBar = binding.inheritanceSettingsDisplayIconBar.isChecked
            Global.settings.diagram.interactiveIconBar = binding.inheritanceSettingsInteractiveIconBar.isChecked
            Global.settings.inheritanceSimplified = binding.inheritanceSettingsSimplified.isChecked
            Global.settings.inheritanceHimariyya = binding.inheritanceSettingsHimariyya.isChecked
            val selectedId = binding.inheritanceSettingsMadhhabGroup.checkedRadioButtonId
            Global.settings.inheritanceMadhhab = when (selectedId) {
                R.id.madhhab_joumhour -> "joumhour"
                R.id.madhhab_hanafi -> "hanafi"
                R.id.madhhab_maliki -> "maliki"
                R.id.madhhab_chafi3i -> "chafi3i"
                R.id.madhhab_hanbali -> "hanbali"
                else -> "joumhour"
            }
            val selectedOmariyataynId = binding.inheritanceSettingsOmariyataynGroup.checkedRadioButtonId
            Global.settings.inheritanceOmariyatayn = when (selectedOmariyataynId) {
                R.id.omariyatayn_omar -> "joumhour"
                R.id.omariyatayn_ibn_abbas -> "ibn_abbas"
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
