package app.familygem.profile

import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.view.ContextMenu
import android.view.ContextMenu.ContextMenuInfo
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import app.familygem.DateConverter
import app.familygem.constant.Choice
import app.familygem.Global
import app.familygem.main.MainActivity
import app.familygem.Memory
import app.familygem.R
import app.familygem.U
import app.familygem.PersonEditorActivity
import app.familygem.constant.Extra
import app.familygem.detail.EventActivity
import app.familygem.detail.ExtensionActivity
import app.familygem.detail.NameActivity
import app.familygem.util.ChangeUtil.placeChangeDate
import app.familygem.util.FamilyUtil.updateSpouseRoles
import app.familygem.util.NoteUtil
import app.familygem.util.PersonUtil
import app.familygem.util.TreeUtil
import app.familygem.util.Util
import app.familygem.util.sex
import app.familygem.util.writeContent
import app.familygem.util.writeTitle
import org.folg.gedcom.model.EventFact
import org.folg.gedcom.model.GedcomTag
import org.folg.gedcom.model.MediaContainer
import org.folg.gedcom.model.Name
import org.folg.gedcom.model.Note
import org.folg.gedcom.model.NoteContainer
import org.folg.gedcom.model.SourceCitation
import org.folg.gedcom.model.SourceCitationContainer
import java.util.Collections

class FactsFragment : BaseFragment() {

    private val choosePersonLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val bondId = result.data?.getStringExtra(Extra.RELATIVE_ID)
            if (bondId != null) {
                val freedomValue = person.eventsFacts.find { it.tag == "_FREE" }?.value ?: "Free"
                val tag = if (freedomValue.equals("mou3taq", true)) "_LIBERATOR" else "_MASTER"
                PersonUtil.saveFact(person, tag, "@$bondId@")
                TreeUtil.save(true, person)
                refresh()
            }
        }
    }

    override fun createContent() {
        if (prepareContent()) {
            person.names.forEach { placeEvent(layout, it.writeTitle(), U.firstAndLastName(it, " "), it) }

            val customTags = listOf("STATUS", "RELI", "_FREE", "SEX", "_PREG")
            val existingEvents = person.eventsFacts.toMutableList()
            existingEvents.removeAll { it.tag == "_DISA" || it.tag == "_HERM" || it.tag == "_MASTER" || it.tag == "_LIBERATOR" }
            if (!person.sex.isFemale()) existingEvents.removeAll { it.tag == "_PREG" }

            // Display custom tags at the top of the list for better visibility
            customTags.forEach { tag ->
                if (tag == "_PREG" && !person.sex.isFemale()) return@forEach
                val fact = existingEvents.find { it.tag == tag } ?: EventFact().apply { this.tag = tag }
                placeEvent(layout, fact.writeTitle(), fact.writeContent(), fact)
                existingEvents.remove(fact)
            }

            existingEvents.forEach { placeEvent(layout, it.writeTitle(), it.writeContent(), it) }
            U.findExtensions(person).forEach { placeEvent(layout, it.name, it.text, it.gedcomTag) }
            NoteUtil.placeNotes(layout, person)
            U.placeSourceCitations(layout, person)
            placeChangeDate(layout, person.change)
        }
    }

    private fun updateFact(fact: EventFact, value: String) {
        if (!person.eventsFacts.contains(fact)) {
            person.addEventFact(fact)
        }
        fact.value = value
        refresh()
        TreeUtil.save(true, person)
    }

    /** Finds out if it is a name with name pieces or a suffix in the value. */
    private fun isNameComplex(name: Name): Boolean {
        return name.run {
            // Name pieces
            val hasPieces = prefix != null || given != null || surnamePrefix != null || surname != null || suffix != null
                    || fone != null || romn != null
            // Suffix after the surname
            var hasSuffix = false
            value?.trim()?.run { if (indexOf('/') > 0 && lastIndexOf('/') < length - 1) hasSuffix = true }
            hasPieces || hasSuffix
        }
    }

    private var chosenSex = 0

    private fun placeEvent(layout: LinearLayout, title: String, text: String, obj: Any) {
        val eventView = layoutInflater.inflate(R.layout.profile_facts_item, layout, false)
        layout.addView(eventView)
        eventView.findViewById<TextView>(R.id.profileFact_title).text = title
        val textView = eventView.findViewById<TextView>(R.id.profileFact_text)
        val iconView = eventView.findViewById<ImageView>(R.id.profileFact_icon)

        if (text.isEmpty()) textView.visibility = View.GONE
        else {
            textView.text = text
            if (obj is EventFact && obj.date != null) {
                textView.setOnLongClickListener {
                    val dc = DateConverter(obj.date)
                    if (dc.firstDate.date != null) {
                        U.toast(dc.writeConvertedDate())
                        true
                    } else false
                }
                textView.setOnClickListener { (it.parent as? View)?.performClick() }
            }
        }

        if (obj is EventFact) {
            when (obj.tag) {
                "RELI" -> {
                    val value = obj.value ?: "Islam"
                    textView.text = when (value.lowercase()) {
                        "islam" -> getString(R.string.islam)
                        "christianity" -> getString(R.string.christianity)
                        "judaism" -> getString(R.string.judaism)
                        "other" -> getString(R.string.religion_other)
                        else -> value
                    }
                    textView.isVisible = true
                    iconView.setImageResource(when (value.lowercase()) {
                        "islam" -> R.drawable.ic_religion_islam
                        "christianity" -> R.drawable.ic_religion_christianity
                        "judaism" -> R.drawable.ic_religion_judaism
                        else -> R.drawable.ic_religion_other
                    })
                    iconView.isVisible = true
                }
                "_FREE" -> {
                    val value = obj.value ?: "Free"
                    textView.text = when {
                        value.equals("raqeeq", true) -> getString(R.string.raqeeq)
                        value.equals("amat", true) -> getString(R.string.amat)
                        value.equals("oum al-walad", true) -> getString(R.string.oum_al_walad)
                        value.equals("mou3taq", true) -> if (person.sex.isFemale()) getString(R.string.mou3taqa) else getString(R.string.mou3taq)
                        value.equals("slave", true) -> getString(R.string.slave)
                        else -> getString(R.string.free)
                    }
                    textView.isVisible = true
                    iconView.setImageResource(when {
                        value.equals("oum al-walad", true) -> R.drawable.ic_freedom_oum_al_walad
                        value.equals("mou3taq", true) -> R.drawable.ic_freedom_mou3taq
                        listOf("slave", "raqeeq", "amat").any { it.equals(value, true) } -> R.drawable.ic_freedom_slave
                        else -> R.drawable.ic_freedom_free
                    })
                    iconView.isVisible = true

                    if (!value.equals("free", true)) {
                        val bondTag = if (value.equals("mou3taq", true)) "_LIBERATOR" else "_MASTER"
                        val bondFact = person.eventsFacts.find { it.tag == bondTag }
                        var bondId = bondFact?.value
                        val bondName = if (bondId != null) {
                            if (bondId.startsWith("@")) bondId = bondId.substring(1, bondId.length - 1)
                            val bondPerson = Global.gc.getPerson(bondId)
                            if (bondPerson != null) U.properName(bondPerson) else bondId
                        } else {
                            getString(R.string.unknown)
                        }

                        val otherLayout = eventView.findViewById<LinearLayout>(R.id.profileFact_other)
                        val bondLabel = if (bondTag == "_MASTER") getString(R.string.master) else getString(R.string.liberator)

                        val bondView = LinearLayout(context)
                        bondView.orientation = LinearLayout.HORIZONTAL
                        bondView.setBackgroundResource(R.drawable.slug_background)
                        bondView.setPadding(U.dpToPx(8f), U.dpToPx(4f), U.dpToPx(4f), U.dpToPx(4f))

                        val bondText = TextView(context)
                        bondText.text = "$bondLabel: $bondName"
                        bondText.setTextColor(ContextCompat.getColor(requireContext(), R.color.primary))
                        bondView.addView(bondText)

                        if (bondFact?.value != null) {
                            val deleteView = ImageView(context)
                            deleteView.setImageResource(R.drawable.ex)
                            deleteView.setPadding(U.dpToPx(8f), 0, U.dpToPx(4f), 0)
                            val iconParams = LinearLayout.LayoutParams(U.dpToPx(24f), U.dpToPx(24f))
                            deleteView.layoutParams = iconParams
                            deleteView.setOnClickListener {
                                PersonUtil.saveFact(person, bondTag, null)
                                TreeUtil.save(true, person)
                                refresh()
                            }
                            bondView.addView(deleteView)
                        }

                        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        params.setMargins(0, U.dpToPx(4f), 0, 0)
                        bondView.layoutParams = params

                        bondText.setOnClickListener {
                            val pickIntent = Intent(context, MainActivity::class.java)
                            pickIntent.putExtra(Choice.PERSON, true)
                            choosePersonLauncher.launch(pickIntent)
                        }
                        otherLayout.addView(bondView)
                    }
                }
                "_PREG" -> {
                    val isPreg = "Y" == obj.value
                    textView.text = if (isPreg) getString(R.string.yes) else getString(R.string.no)
                    textView.isVisible = true
                    iconView.setImageResource(R.drawable.ic_pregnant)
                    iconView.isVisible = true
                    iconView.alpha = if (isPreg) 1f else 0.3f
                    if (!isPreg) textView.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_veiled))
                }
                "STATUS" -> {
                    val isDead = U.isDead(person)
                    val isDisa = person.eventsFacts.any { it.tag == "_DISA" && it.value == "Y" }
                    textView.text = when {
                        isDead -> getString(R.string.dead)
                        isDisa -> getString(R.string.disappeared)
                        else -> getString(R.string.living)
                    }
                    textView.isVisible = true
                    iconView.setImageResource(when {
                        isDead -> R.drawable.ic_status_dead
                        isDisa -> R.drawable.ic_status_disappeared
                        else -> R.drawable.ic_status_alive
                    })
                    iconView.isVisible = true
                }
                "SEX" -> {
                    val sex = person.sex
                    val sexes: MutableMap<String, String> = LinkedHashMap()
                    sexes["M"] = getString(R.string.male)
                    sexes["F"] = getString(R.string.female)
                    sexes["U"] = getString(R.string.unknown)
                    sexes["H"] = getString(R.string.hermaphrodite)
                    textView.text = sexes[obj.value] ?: sexes["U"]
                    textView.isVisible = true
                    iconView.setImageResource(when {
                        sex.isMale() -> R.drawable.ic_sex_male
                        sex.isFemale() -> R.drawable.ic_sex_female
                        sex.isHermaphrodite() -> R.drawable.ic_sex_herma
                        else -> R.drawable.ic_sex_unknown
                    })
                    iconView.isVisible = true
                }
                "_MASTER" -> {
                    var bondId = obj.value
                    if (bondId != null) {
                        if (bondId.startsWith("@")) bondId = bondId.substring(1, bondId.length - 1)
                        val bondPerson = Global.gc.getPerson(bondId)
                        textView.text = if (bondPerson != null) U.properName(bondPerson) else bondId
                    } else {
                        textView.text = ""
                    }
                    textView.isVisible = true
                    iconView.setImageResource(R.drawable.ic_freedom_slave)
                    iconView.isVisible = true
                }
                "_LIBERATOR" -> {
                    var bondId = obj.value
                    if (bondId != null) {
                        if (bondId.startsWith("@")) bondId = bondId.substring(1, bondId.length - 1)
                        val bondPerson = Global.gc.getPerson(bondId)
                        textView.text = if (bondPerson != null) U.properName(bondPerson) else bondId
                    } else {
                        textView.text = ""
                    }
                    textView.isVisible = true
                    iconView.setImageResource(R.drawable.ic_freedom_mou3taq)
                    iconView.isVisible = true
                }
            }
        }

        if (Global.settings.expert && obj is SourceCitationContainer) {
            val sourceCitations = obj.sourceCitations
            val sourceView = eventView.findViewById<TextView>(R.id.profileFact_sources)
            if (sourceCitations.isNotEmpty()) {
                sourceView.text = sourceCitations.size.toString()
                sourceView.visibility = View.VISIBLE
            }
        }
        val otherLayout = eventView.findViewById<LinearLayout>(R.id.profileFact_other)
        if (obj is NoteContainer) NoteUtil.placeNotes(otherLayout, obj, false)
        eventView.setTag(R.id.tag_object, obj)
        registerForContextMenu(eventView)
        if (obj is Name) {
            U.placeMedia(otherLayout, obj as MediaContainer, false)
            eventView.setOnClickListener {
                // If it is a complex name, suggests expert mode
                if (!Global.settings.expert && isNameComplex(obj)) {
                    AlertDialog.Builder(requireContext()).setMessage(R.string.complex_tree_advanced_tools)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            Global.settings.expert = true
                            Global.settings.save()
                            Memory.add(obj)
                            startActivity(Intent(context, NameActivity::class.java))
                        }.setNegativeButton(android.R.string.cancel) { _, _ ->
                            Memory.add(obj)
                            startActivity(Intent(context, NameActivity::class.java))
                        }.show()
                } else {
                    Memory.add(obj)
                    startActivity(Intent(context, NameActivity::class.java))
                }
            }
        } else if (obj is EventFact) {
            val customTags = listOf("STATUS", "RELI", "_FREE", "SEX", "_PREG", "_MASTER", "_LIBERATOR")
            if (customTags.contains(obj.tag)) {
                when (obj.tag) {
                    "STATUS" -> {
                        val statusOptions = arrayOf(getString(R.string.living), getString(R.string.dead), getString(R.string.disappeared))
                        val isDead = U.isDead(person)
                        val isDisa = person.eventsFacts.any { it.tag == "_DISA" && it.value == "Y" }
                        val selected = when {
                            isDead -> 1
                            isDisa -> 2
                            else -> 0
                        }

                        eventView.setOnClickListener {
                            AlertDialog.Builder(requireContext())
                                .setSingleChoiceItems(statusOptions, selected) { dialog, which ->
                                    when (which) {
                                        0 -> { // Living
                                            person.eventsFacts.removeAll { it.tag == "DEAT" || it.tag == "BURI" || it.tag == "_DISA" }
                                        }
                                        1 -> { // Dead
                                            person.eventsFacts.removeAll { it.tag == "_DISA" }
                                            if (!U.isDead(person)) {
                                                val death = EventFact()
                                                death.tag = "DEAT"
                                                person.addEventFact(death)
                                            }
                                        }
                                        2 -> { // Disappeared
                                            person.eventsFacts.removeAll { it.tag == "DEAT" || it.tag == "BURI" }
                                            if (!person.eventsFacts.any { it.tag == "_DISA" }) {
                                                val disa = EventFact()
                                                disa.tag = "_DISA"
                                                disa.value = "Y"
                                                person.addEventFact(disa)
                                            }
                                        }
                                    }
                                    dialog.dismiss()
                                    TreeUtil.save(true, person)
                                    refresh()
                                }.show()
                        }
                    }
                    "SEX" -> {
                        val sexes: MutableMap<String, String> = LinkedHashMap()
                        sexes["M"] = getString(R.string.male)
                        sexes["F"] = getString(R.string.female)
                        sexes["U"] = getString(R.string.unknown)
                        sexes["H"] = getString(R.string.hermaphrodite)
                        chosenSex = 0
                        for ((key, _) in sexes) {
                            if (obj.value == key) break
                            chosenSex++
                        }
                        if (chosenSex > 3) chosenSex = -1
                        eventView.setOnClickListener {
                            AlertDialog.Builder(requireContext())
                                .setSingleChoiceItems(sexes.values.toTypedArray<String>(), chosenSex) { dialog: DialogInterface, item: Int ->
                                    if (!person.eventsFacts.contains(obj)) {
                                        person.addEventFact(obj)
                                    }
                                    obj.value = ArrayList(sexes.keys)[item]
                                    updateSpouseRoles(person)
                                    if (obj.value != "F") {
                                        person.eventsFacts.removeAll { it.tag == "_PREG" }
                                    }
                                    dialog.dismiss()
                                    refresh()
                                    TreeUtil.save(true, person)
                                }.show()
                        }
                    }
                    "RELI" -> {
                        val religions = arrayOf(getString(R.string.islam), getString(R.string.christianity), getString(R.string.judaism), getString(R.string.religion_other))
                        val values = arrayOf("Islam", "Christianity", "Judaism", "Other")
                        val value = obj.value ?: "Islam"
                        val selected = values.indexOfFirst { it.equals(value, ignoreCase = true) }.let { if (it == -1) 0 else it }
                        eventView.setOnClickListener {
                            AlertDialog.Builder(requireContext())
                                .setSingleChoiceItems(religions, selected) { dialog, which ->
                                    updateFact(obj, values[which])
                                    dialog.dismiss()
                                }.show()
                        }
                    }
                    "_FREE" -> {
                        val isFemale = person.sex.isFemale()
                        val freedomOptions = if (isFemale) {
                            listOf("Free", "Amat", "Oum al-walad", "Mou3taq")
                        } else {
                            listOf("Free", "Raqeeq", "Mou3taq")
                        }
                        val labels = freedomOptions.map { opt ->
                            when {
                                opt == "Free" -> getString(R.string.free)
                                opt == "Amat" -> getString(R.string.amat)
                                opt == "Oum al-walad" -> getString(R.string.oum_al_walad)
                                opt == "Mou3taq" -> if (isFemale) getString(R.string.mou3taqa) else getString(R.string.mou3taq)
                                opt == "Raqeeq" -> getString(R.string.raqeeq)
                                else -> opt
                            }
                        }.toTypedArray()

                        val current = obj.value ?: "Free"
                        val selected = freedomOptions.indexOfFirst { it.equals(current, true) }.let { if (it == -1) 0 else it }

                        eventView.setOnClickListener {
                            AlertDialog.Builder(requireContext())
                                .setSingleChoiceItems(labels, selected) { dialog, which ->
                                    updateFact(obj, freedomOptions[which])
                                    dialog.dismiss()
                                }.show()
                        }
                    }
                    "_PREG" -> {
                        eventView.setOnClickListener {
                            if (person.sex.isFemale()) {
                                updateFact(obj, if ("Y" == obj.value) "N" else "Y")
                            }
                        }
                    }
                    "_MASTER", "_LIBERATOR" -> {
                        // Lines removed, logic handled in _FREE
                    }
                }
            } else { // All other events
                U.placeMedia(otherLayout, obj as MediaContainer, false)
                eventView.setOnClickListener {
                    Memory.add(obj)
                    startActivity(Intent(context, EventActivity::class.java))
                }
            }
        } else if (obj is GedcomTag) {
            eventView.setOnClickListener {
                Memory.add(obj)
                startActivity(Intent(context, ExtensionActivity::class.java))
            }
        }
    }

    // Context menu
    private lateinit var pieceView: View
    private lateinit var pieceObject: Any
    private var sharedNoteIndex = 0

    override fun onCreateContextMenu(menu: ContextMenu, view: View, info: ContextMenuInfo?) {
        pieceView = view
        pieceObject = view.getTag(R.id.tag_object)
        when (pieceObject) {
            is Name -> {
                menu.add(0, 200, 0, R.string.copy)
                if (person.names.indexOf(pieceObject) > 0)
                    menu.add(0, 201, 0, R.string.move_up)
                if (person.names.indexOf(pieceObject) < person.names.size - 1)
                    menu.add(0, 202, 0, R.string.move_down)
                menu.add(0, 203, 0, R.string.delete)
            }
            is EventFact -> {
                val fact = pieceObject as EventFact
                val customTags = listOf("STATUS", "RELI", "_FREE", "SEX", "_PREG")
                if (view.findViewById<View>(R.id.profileFact_text).isVisible)
                    menu.add(0, 210, 0, R.string.copy)
                
                if (fact.tag == "_FREE") {
                    menu.add(0, 214, 0, R.string.freedom) // Item to change status
                }

                if (!customTags.contains(fact.tag)) {
                    if (person.eventsFacts.indexOf(pieceObject) > 0)
                        menu.add(0, 211, 0, R.string.move_up)
                    if (person.eventsFacts.indexOf(pieceObject) < person.eventsFacts.size - 1)
                        menu.add(0, 212, 0, R.string.move_down)
                    menu.add(0, 213, 0, R.string.delete)
                } else if (fact.tag == "_MASTER" || fact.tag == "_LIBERATOR") {
                    if (fact.value != null) {
                        menu.add(0, 213, 0, R.string.delete)
                    }
                }
            }
            is GedcomTag -> {
                menu.add(0, 220, 0, R.string.copy)
                menu.add(0, 221, 0, R.string.delete)
            }
            is Note -> {
                if (view.findViewById<TextView>(R.id.note_text).text.isNotEmpty())
                    menu.add(0, 225, 0, R.string.copy)
                val note = pieceObject as Note
                if (note.id != null) { // Shared note
                    sharedNoteIndex = person.noteRefs.indexOf(view.getTag(R.id.tag_ref))
                    if (sharedNoteIndex > 0)
                        menu.add(0, 226, 0, R.string.move_up)
                    if (sharedNoteIndex < person.noteRefs.size - 1)
                        menu.add(0, 227, 0, R.string.move_down)
                    menu.add(0, 228, 0, R.string.unlink)
                } else { // Simple note
                    if (person.notes.indexOf(note) > 0)
                        menu.add(0, 229, 0, R.string.move_up)
                    if (person.notes.indexOf(note) < person.notes.size - 1)
                        menu.add(0, 230, 0, R.string.move_down)
                }
                menu.add(0, 231, 0, R.string.delete)
            }
            is SourceCitation -> {
                menu.add(0, 240, 0, R.string.copy)
                if (person.sourceCitations.indexOf(pieceObject) > 0)
                    menu.add(0, 241, 0, R.string.move_up)
                if (person.sourceCitations.indexOf(pieceObject) < person.sourceCitations.size - 1)
                    menu.add(0, 242, 0, R.string.move_down)
                menu.add(0, 243, 0, R.string.delete)
            }
        }
    }

    override fun onContextItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            200, 210, 220 -> {
                U.copyToClipboard(
                    pieceView.findViewById<TextView>(R.id.profileFact_title).text,
                    pieceView.findViewById<TextView>(R.id.profileFact_text).text
                )
                return true
            }
            201 -> swapNames(-1)
            202 -> swapNames(1)
            203 -> return confirmDelete {
                person.names.remove(pieceObject)
                Memory.setInstanceAndAllSubsequentToNull(pieceObject)
            }
            211 -> swapEvents(-1)
            212 -> swapEvents(1)
            213 -> return confirmDelete {
                val fact = pieceObject as EventFact
                val customTags = listOf("STATUS", "RELI", "_FREE", "SEX", "_PREG")
                if (customTags.contains(fact.tag)) {
                    fact.value = null
                    if (fact.tag == "RELI") fact.value = "Islam"
                    if (fact.tag == "_FREE") fact.value = "Free"
                    if (fact.tag == "SEX") fact.value = "U"
                    if (fact.tag == "_FREE") {
                        person.eventsFacts.removeAll { it.tag == "_MASTER" || it.tag == "_LIBERATOR" }
                    }
                } else {
                    person.eventsFacts.remove(pieceObject)
                }
                Memory.setInstanceAndAllSubsequentToNull(pieceObject)
                TreeUtil.save(true, person)
                refresh()
            }
            214 -> { // Change Freedom Status
                val fact = pieceObject as EventFact
                val isFemale = person.sex.isFemale()
                val freedomOptions = if (isFemale) {
                    listOf("Free", "Amat", "Oum al-walad", "Mou3taq")
                } else {
                    listOf("Free", "Raqeeq", "Mou3taq")
                }
                val labels = freedomOptions.map { opt ->
                    when {
                        opt == "Free" -> getString(R.string.free)
                        opt == "Amat" -> getString(R.string.amat)
                        opt == "Oum al-walad" -> getString(R.string.oum_al_walad)
                        opt == "Mou3taq" -> if (isFemale) getString(R.string.mou3taqa) else getString(R.string.mou3taq)
                        opt == "Raqeeq" -> getString(R.string.raqeeq)
                        else -> opt
                    }
                }.toTypedArray()

                val current = fact.value ?: "Free"
                val selected = freedomOptions.indexOfFirst { it.equals(current, true) }.let { if (it == -1) 0 else it }

                AlertDialog.Builder(requireContext())
                    .setSingleChoiceItems(labels, selected) { dialog, which ->
                        updateFact(fact, freedomOptions[which])
                        dialog.dismiss()
                    }.show()
                return true
            }
            221 -> return confirmDelete { U.deleteExtension(pieceObject as GedcomTag, person, pieceView) }
            225 -> {
                U.copyToClipboard(getText(R.string.note), pieceView.findViewById<TextView>(R.id.note_text).text)
                return true
            }
            226 -> swapSharedNotes(-1)
            227 -> swapSharedNotes(1)
            228 -> person.noteRefs.removeAt(sharedNoteIndex)
            229 -> swapNotes(-1)
            230 -> swapNotes(1)
            231 -> return confirmDelete(false) {
                val leaders = U.deleteNote(pieceObject as Note)
                TreeUtil.save(true, *leaders)
            }
            240 -> {
                U.copyToClipboard(
                    getText(R.string.source_citation),
                    ("${pieceView.findViewById<TextView>(R.id.source_text).text}\n" +
                            pieceView.findViewById<TextView>(R.id.sourceCitation_text).text)
                )
                return true
            }
            241 -> swapSourceCitations(-1)
            242 -> swapSourceCitations(1)
            243 -> return confirmDelete {
                person.sourceCitations.remove(pieceObject)
                Memory.setInstanceAndAllSubsequentToNull(pieceObject)
            }
            else -> return false
        }
        TreeUtil.save(true, person)
        refresh()
        return true
    }

    private fun confirmDelete(save: Boolean = true, action: () -> Unit): Boolean {
        Util.confirmDelete(requireContext()) {
            action()
            if (save) TreeUtil.save(true, person)
            refresh()
        }
        return true
    }

    private fun swapNames(direction: Int) {
        val index = person.names.indexOf(pieceObject)
        Collections.swap(person.names, index, index + direction)
    }

    private fun swapEvents(direction: Int) {
        val index = person.eventsFacts.indexOf(pieceObject)
        Collections.swap(person.eventsFacts, index, index + direction)
    }

    private fun swapSharedNotes(direction: Int) {
        Collections.swap(person.noteRefs, sharedNoteIndex, sharedNoteIndex + direction)
    }

    private fun swapNotes(direction: Int) {
        val index = person.notes.indexOf(pieceObject)
        Collections.swap(person.notes, index, index + direction)
    }

    private fun swapSourceCitations(direction: Int) {
        val index = person.sourceCitations.indexOf(pieceObject)
        Collections.swap(person.sourceCitations, index, index + direction)
    }
}
