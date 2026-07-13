package app.familyirth.ui

import android.os.Bundle
import android.view.MenuItem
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

        val saveSettings = binding.inheritanceSettingsSaveSettings
        saveSettings.isChecked = Global.settings.saveInheritanceSettings
        saveSettings.setOnCheckedChangeListener { _, _ ->
            maySave = true
        }

        val showInheritance = binding.inheritanceSettingsShowInheritance
        showInheritance.isChecked = Global.settings.diagram.showInheritance
        showInheritance.setOnCheckedChangeListener { _, isChecked ->
            binding.inheritanceSettingsShowInheritanceBar.isEnabled = isChecked
            maySave = true
        }

        val showInheritanceBar = binding.inheritanceSettingsShowInheritanceBar
        showInheritanceBar.isChecked = Global.settings.diagram.showInheritanceBar
        showInheritanceBar.isEnabled = showInheritance.isChecked
        showInheritanceBar.setOnCheckedChangeListener { _, _ ->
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

        val awl = binding.inheritanceSettingsAwl
        awl.isChecked = Global.settings.inheritanceAwl == "joumhour"
        awl.setOnCheckedChangeListener { _, _ ->
            maySave = true
        }

        val omariyatayn = binding.inheritanceSettingsOmariyatayn
        omariyatayn.isChecked = Global.settings.inheritanceOmariyatayn == "joumhour"
        omariyatayn.setOnCheckedChangeListener { _, _ ->
            maySave = true
        }

        val radd = binding.inheritanceSettingsRadd
        radd.isChecked = Global.settings.inheritanceRadd == "joumhour"
        radd.setOnCheckedChangeListener { _, _ ->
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
        group.setOnCheckedChangeListener { _, checkedId ->
            maySave = true
            when (checkedId) {
                R.id.madhhab_hanafi -> {
                    binding.inheritanceSettingsHimariyya.isChecked = false
                    binding.inheritanceSettingsOmariyatayn.isChecked = true
                    binding.inheritanceSettingsAwl.isChecked = true
                }
                R.id.madhhab_hanbali -> {
                    binding.inheritanceSettingsHimariyya.isChecked = false
                    binding.inheritanceSettingsOmariyatayn.isChecked = true
                    binding.inheritanceSettingsAwl.isChecked = true
                }
                R.id.madhhab_maliki -> {
                    binding.inheritanceSettingsHimariyya.isChecked = true
                    binding.inheritanceSettingsOmariyatayn.isChecked = true
                    binding.inheritanceSettingsAwl.isChecked = true
                }
                R.id.madhhab_chafi3i -> {
                    binding.inheritanceSettingsHimariyya.isChecked = true
                    binding.inheritanceSettingsOmariyatayn.isChecked = true
                    binding.inheritanceSettingsAwl.isChecked = true
                }
                R.id.madhhab_joumhour -> {
                    binding.inheritanceSettingsHimariyya.isChecked = true
                    binding.inheritanceSettingsOmariyatayn.isChecked = true
                    binding.inheritanceSettingsAwl.isChecked = true
                    binding.inheritanceSettingsRadd.isChecked = true
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (maySave) {
            Global.settings.saveInheritanceSettings = binding.inheritanceSettingsSaveSettings.isChecked
            Global.settings.diagram.showInheritance = binding.inheritanceSettingsShowInheritance.isChecked
            Global.settings.diagram.showInheritanceBar = binding.inheritanceSettingsShowInheritanceBar.isChecked
            Global.settings.diagram.displayIconBar = binding.inheritanceSettingsDisplayIconBar.isChecked
            Global.settings.diagram.interactiveIconBar = binding.inheritanceSettingsInteractiveIconBar.isChecked
            Global.settings.inheritanceSimplified = binding.inheritanceSettingsSimplified.isChecked
            Global.settings.inheritanceHimariyya = binding.inheritanceSettingsHimariyya.isChecked
            Global.settings.inheritanceOmariyatayn = if (binding.inheritanceSettingsOmariyatayn.isChecked) "joumhour" else "ibn_abbas"
            Global.settings.inheritanceAwl = if (binding.inheritanceSettingsAwl.isChecked) "joumhour" else "ibn_abbas"
            Global.settings.inheritanceRadd = if (binding.inheritanceSettingsRadd.isChecked) "joumhour" else "uthman"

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
