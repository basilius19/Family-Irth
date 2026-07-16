package app.familygem.util

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import app.familygem.Global
import app.familygem.R
import app.familygem.U
import app.familygem.constant.Relation
import app.familygem.detail.FamilyActivity
import app.familygem.profile.ProfileActivity
import org.folg.gedcom.model.EventFact
import org.folg.gedcom.model.Family
import org.folg.gedcom.model.Person

var Person.sex: SexUtil
    get() = SexUtil(eventsFacts.find { it.tag == "SEX" })
    set(value) = value.setSex(this, value)

fun Person.getFamilyLabels(context: Context, spouseFam: Family? = null): Array<String?> {
    val labels = arrayOfNulls<String>(2)
    if (getParentFamilies(Global.gc).isNotEmpty()) {
        labels[0] = context.getString(R.string.family_as_child)
    }
    val spouseFamilies = getSpouseFamilies(Global.gc)
    if (spouseFamilies.isNotEmpty()) {
        labels[1] = if (spouseFamilies.size == 1) context.getString(R.string.family_as_spouse)
        else context.getString(R.string.families)
    }
    return labels
}

fun Person.countRelatives(): Int {
    val relatives = mutableSetOf<String>()
    getParentFamilies(Global.gc).forEach { fam ->
        fam.husbandRefs.forEach { relatives.add(it.ref) }
        fam.wifeRefs.forEach { relatives.add(it.ref) }
        fam.childRefs.forEach { relatives.add(it.ref) }
    }
    getSpouseFamilies(Global.gc).forEach { fam ->
        fam.husbandRefs.forEach { relatives.add(it.ref) }
        fam.wifeRefs.forEach { relatives.add(it.ref) }
        fam.childRefs.forEach { relatives.add(it.ref) }
    }
    relatives.remove(this.id)
    return relatives.size
}

fun Person.delete(): Array<Family> {
    val families = (getParentFamilies(Global.gc) + getSpouseFamilies(Global.gc)).toSet()
    families.forEach { FamilyUtil.unlinkPerson(this, it) }
    Global.gc.people.remove(this)
    return families.toTypedArray()
}

object PersonUtil {

    val lineageTypes = arrayOf<String?>(null, "birth", "adopted", "foster", "milk")
    private val lineageTextIds = intArrayOf(R.string.undefined, R.string.biological, R.string.adopted, R.string.foster, R.string.milk)

    @JvmStatic
    fun placeSmallPerson(layout: LinearLayout, person: Person): View {
        val view = LayoutInflater.from(layout.context).inflate(R.layout.small_person_layout, layout, false)
        layout.addView(view)
        val nameView = view.findViewById<TextView>(R.id.smallPerson_name)
        nameView.text = U.properName(person)
        val detailView = view.findViewById<TextView>(R.id.smallPerson_detail)
        detailView.text = U.details(person, detailView)
        return view
    }

    @JvmStatic
    fun writeTitles(person: Person): String {
        return person.eventsFacts.filter { it.tag == "TITL" }.joinToString(", ") { it.value ?: "" }
    }

    @JvmStatic
    fun writeRole(person: Person, family: Family?, relation: Relation): String {
        val isFemale = person.sex.isFemale()
        return when (relation) {
            Relation.PARENT -> {
                if (isFemale) Global.context.getString(R.string.mother)
                else Global.context.getString(R.string.father)
            }
            Relation.PARTNER -> {
                if (family != null && U.areMarried(family)) {
                    if (isFemale) Global.context.getString(R.string.wife)
                    else Global.context.getString(R.string.husband)
                } else {
                    Global.context.getString(R.string.partner)
                }
            }
            Relation.CHILD -> {
                if (isFemale) Global.context.getString(R.string.daughter)
                else Global.context.getString(R.string.son)
            }
            Relation.SIBLING, Relation.HALF_SIBLING, Relation.PATERNAL_HALF_SIBLING, Relation.MATERNAL_HALF_SIBLING -> {
                if (isFemale) Global.context.getString(R.string.sister)
                else Global.context.getString(R.string.brother)
            }
        }
    }

    @JvmStatic
    fun writeLineage(person: Person, family: Family): String {
        return person.parentFamilyRefs.firstOrNull { it.ref == family.id }.let { ref ->
            lineageTypes.indexOf(ref?.relationshipType).let {
                if (it > 0) " – ${Global.context.getString(lineageTextIds[it])}" else ""
            }
        }
    }

    @JvmStatic
    fun chooseLineage(context: Context, person: Person, family: Family) {
        person.parentFamilyRefs.firstOrNull { it.ref == family.id }?.apply {
            val texts = lineageTextIds.map { context.getString(it) }.toTypedArray()
            lineageTypes.indexOf(relationshipType).let {
                AlertDialog.Builder(context).setSingleChoiceItems(texts, it) { dialog, selected ->
                    relationshipType = lineageTypes[selected]
                    dialog.dismiss()
                    if (context is ProfileActivity) context.refresh()
                    else if (context is FamilyActivity) context.refresh()
                    TreeUtil.save(true, person)
                }.show()
            }
        }
    }

    @JvmStatic
    fun saveFact(person: Person, tag: String, value: String?) {
        var found = false
        val iterator = person.eventsFacts.iterator()
        while (iterator.hasNext()) {
            val fact = iterator.next()
            if (fact.tag == tag) {
                if (value == null) {
                    iterator.remove()
                } else {
                    fact.value = value
                }
                found = true
                break
            }
        }
        if (!found && value != null) {
            val fact = EventFact()
            fact.tag = tag
            fact.value = value
            person.addEventFact(fact)
        }
    }
}
