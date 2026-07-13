package app.familyirth

import android.util.Log
import org.folg.gedcom.model.*
import app.familygem.Global
import app.familygem.Settings
import app.familygem.util.TreeUtil
import app.familygem.util.sex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object TestCasesPopulator {
    suspend fun populate() = withContext(Dispatchers.IO) {
        Log.d("TestCasesPopulator", "Starting population")
        val basicsPath = "test-cases/basics/"
        val almwareethPath = "test-cases/almwareeth/"
        
        // 1. Basics Cases (ilmsummit.org)
        val basicsCases = listOf(
            "Wife 1, Son 1",
            "Husband 1, Mother 1, MaternalBrother 1, FullUncle 1",
            "Daughter 1, FullSister 2",
            "Daughter 2, PaternalSister 1",
            "Daughter 1, GrandDaughter 1, FullSister 2",
            "Father 1, FullBrother 1",
            "Wife 1, Son 1, Mother 1",
            "Husband 1, FullSister 2",
            "Husband 1, Father 1, Mother 1",
            "Wife 1, Father 1, Mother 1",
            "Husband 1, Mother 1, FullBrother 2, MaternalBrother 2",
            "Daughter 2",
            "Mother 1, FullSister 1",
            "PaternalGrandMother 1, FullSister 1, MaternalBrother 1",
            "Daughter 1, GrandDaughter 2",
            "Mother 1, MaternalBrother 3",
            "Wife 1, FullSister 2",
            "Wife 1, Daughter 1, Mother 1",
            "Wife 1, Mother 1, MaternalBrother 1",
            "Wife 2, PaternalGrandMother 1, MaternalGrandMother 1, MaternalBrother 2",
            "Wife 1, Daughter 1, Mother 1, FullBrother 1",
            "Son 1, Mother 1, PaternalGrandMother 1, FullUncle 1",
            "Wife 1, Mother 1, FullUncle 1",
            "Wife 1, Son 1, Mother 1, FullUncle 1",
            "Wife 1, Daughter 1, Mother 1, FullUncle 1",
            "Wife 1, Son 2, Mother 1, FullUncle 1",
            "Wife 1, Son 1, Daughter 1, Mother 1, FullUncle 1",
            "Wife 1, Daughter 2, Mother 1, FullUncle 1",
            "(Empty)",
            "Husband 1, Son 1",
            "Husband 1, Son 1, Daughter 1",
            "Husband 1, FullBrother 1, FullSister 1",
            "Daughter 2, Father 1, Mother 1",
            "Daughter 2, MaternalBrother 2",
            "Son 3",
            "Son 1, Daughter 2",
            "FullBrother 2, FullSister 1",
            "Father 1, Mother 1, FullSister 2",
            "Husband 1, FullSister 1",
            "Wife 1, Daughter 1, Mother 1, FullUncle 1",
            "Husband 1, Daughter 1, Father 1",
            "Husband 1, GrandDaughter 1, FullCousin 1",
            "Mother 1, FullBrother 2",
            "Mother 1, PaternalBrother 1, MaternalBrother 1",
            "Wife 2, Mother 1, FullNephew 1",
            "Wife 1, Daughter 2, PaternalCousinsGrandSon 1",
            "Daughter 1, GrandSon 1",
            "Daughter 1, PaternalCousinsGrandSon 1",
            "Husband 1, PaternalGrandMother 1, MaternalBrother 1, FullUncle 1",
            "Wife 1, Father 1",
            "Wife 1, Son 1, Father 1",
            "Wife 1, Daughter 1, FullBrother 1",
            "Mother 1, FullBrother 1, MaternalBrother 1",
            "Daughter 1, Mother 1, PaternalBrother 1",
            "Wife 1, Daughter 1, Father 1",
            "Husband 1, Mother 1, FullBrother 1",
            "Wife 1, Son 1, Mother 1",
            "Wife 1, Son 1, Father 1, Mother 1",
            "Wife 1, Daughter 1, Mother 1, FullBrother 1",
            "Wife 1, Daughter 1, Father 1, Mother 1, FullBrother 1",
            "Wife 1, Daughter 1, GrandDaughter 1, Mother 1, FullBrother 1",
            "Wife 1, Daughter 3, PaternalGrandMother 1, FullBrother 1",
            "Wife 1, Daughter 3, FullBrother 1",
            "Daughter 3, PaternalUncle 1",
            "Wife 2, FullSister 3, PaternalBrother 3",
            "Wife 2, PaternalGrandMother 3, MaternalBrother 3, FullUncle 2",
            "Son 1, Daughter 1",
            "FullBrother 1, FullSister 1",
            "Son 1, Daughter 2, Father 1",
            "Wife 1, PaternalBrother 1, PaternalSister 1",
            "Mother 1, FullBrother 1, FullSister 2",
            "Daughter 2, GrandSon 1, GrandDaughter 1",
            "Husband 1, GrandSon 1, GrandDaughter 2",
            "FullUncle 1",
            "PaternalCousinsGrandSon 1",
            "Son 3, Daughter 1",
            "Wife 1, Son 3, Daughter 1",
            "Wife 1, Son 1, Daughter 1",
            "Husband 1, Son 1, Daughter 1",
            "Husband 1, PaternalBrother 1, PaternalSister 1",
            "Son 1, Daughter 2, Mother 1",
            "Wife 1, Son 1, Daughter 2, Mother 1",
            "Daughter 2, GrandSon 3, GrandDaughter 2",
            "Husband 1, FullSister 1, PaternalBrother 1, PaternalSister 1",
            "Wife 2, Son 1, Daughter 1, Mother 1",
            "Wife 1, GrandSon 1, GrandDaughter 1, Father 1, Mother 1",
            "Husband 1, Daughter 1, Mother 1, FullSister 1",
            "Wife 1, Daughter 2, FullSister 1",
            "GrandDaughter 2, FullSister 3",
            "Daughter 1, GrandDaughter 1, FullSister 2",
            "Daughter 3, FullSister 3",
            "Daughter 1, GrandDaughter 1, Mother 1, PaternalSister 2",
            "Wife 2, FullBrother 3, FullSister 1",
            "Wife 1, Daughter 1, FullBrother 1, FullUncle 1",
            "Mother 1, PaternalGrandMother 1, FullBrother 1, PaternalBrother 1",
            "Wife 1, FullBrother 2, FullSister 1, FullUncle 1",
            "Wife 2, Daughter 1, Father 1, GrandFather 1, FullBrother 1",
            "Husband 1, Mother 1, FullBrother 1, FullSister 1, FullUncle 1",
            "Son 1, Father 1, Mother 1, FullBrother 1",
            "Wife 1, Son 1, Father 1, PaternalNephew 1",
            "Husband 1, FullSister 1, PaternalSister 1",
            "FullBrother 1, PaternalBrother 1, PaternalSister 1",
            "Daughter 1, FullSister 2, PaternalBrother 1",
            "Daughter 2, FullSister 3, FullNephew 1",
            "Daughter 1, GrandDaughter 1, Mother 1, PaternalSister 2, FullUncle 1",
            "Husband 1, Son 2, Daughter 1, Father 1, Mother 1, GrandFather 1, FullBrother 1",
            "Husband 1, PaternalGrandMother 1, FullSister 1",
            "Husband 1, Mother 1, FullSister 1",
            "Husband 1, PaternalSister 2, MaternalBrother 2",
            "Husband 1, Mother 1, FullSister 1, PaternalSister 1, MaternalSister 1",
            "Husband 1, Mother 1, FullSister 1, PaternalSister 1, MaternalSister 2",
            "Husband 1, Daughter 2, Mother 1",
            "Wife 1, Mother 1, PaternalSister 2",
            "Wife 1, FullSister 2, MaternalBrother 2",
            "Husband 1, Daughter 2, Father 1, Mother 1",
            "Wife 1, Mother 1, PaternalSister 2, MaternalBrother 2",
            "Wife 1, Daughter 2, Father 1, Mother 1",
            "Daughter 3",
            "Husband 1, Mother 1",
            "Wife 1, PaternalGrandMother 1, MaternalSister 2",
            "Wife 1, Daughter 2, Mother 1",
            "Husband 1, Mother 1, FullSister 1, PaternalSister 1, MaternalSister 1",
            "Wife 1, Father 1, Mother 1, FullUncle 1",
            "Husband 1, PaternalGrandMother 1, MaternalBrother 1, PaternalCousin 1",
            "Wife 1, Father 1, Mother 1, MaternalBrother 2",
            "Husband 1, Mother 1, GrandFather 1",
            "Husband 1, Mother 1, PaternalBrother 2, MaternalBrother 2",
            "Husband 1, FullSister 1, PaternalSister 1",
            "Husband 1, FullSister 1, PaternalBrother 1, PaternalSister 1",
            "GrandFather 1, FullBrother 3",
            "Wife 1, Daughter 2, Mother 1, GrandFather 1, PaternalBrother 1",
            "Mother 1, GrandFather 1, FullSister 1, PaternalBrother 1, PaternalSister 1",
            "Husband 1, Daughter 1, GrandDaughter 1, GrandFather 1, FullBrother 1",
            "Husband 1, Mother 1, GrandFather 1, FullSister 1",
            "Husband 1, Mother 1, FullSister 2",
            "Husband 1, Mother 1, FullSister 1, MaternalSister 2"
        )

        basicsCases.forEachIndexed { index, heirsDesc ->
            val id = index + 1
            val treeId = 30000 + id
            if (Global.settings.getTree(treeId) == null) {
                val title = "#$id ($heirsDesc)"
                val gedcom = buildGedcom(heirsDesc)
                val tree = Settings.Tree(treeId, title, gedcom.people.size, 1, "I1", null, null, 0, basicsPath, null)
                withContext(Dispatchers.Main) { Global.settings.addTree(tree) }
                TreeUtil.saveJson(gedcom, treeId, false)
            }
        }

        // 2. Almwareeth Cases (Sync with almwareeth.com)
        val almCases = listOf(
            Pair("Mother 1, GrandDaughter 3, FullUncle 2", "https://almwareeth.com/masaala/ng5w0l7s"),
            Pair("Husband 1, Mother 1, FullBrother 1, MaternalBrother 2", "https://almwareeth.com/masaala/mushtarakah"),
            Pair("Wife 1, Mother 1, Father 1", "https://almwareeth.com/masaala/umariyyah_wife"),
            Pair("Husband 1, Mother 1, Father 1", "https://almwareeth.com/masaala/umariyyah_husband")
        )

        almCases.forEachIndexed { index, (heirsDesc, url) ->
            val treeId = 40000 + index + 1
            if (Global.settings.getTree(treeId) == null) {
                val title = "Almwareeth #${index + 1} ($heirsDesc)"
                val gedcom = buildGedcom(heirsDesc)
                val tree = Settings.Tree(treeId, title, gedcom.people.size, 1, "I1", null, null, 0, almwareethPath, url)
                withContext(Dispatchers.Main) { Global.settings.addTree(tree) }
                TreeUtil.saveJson(gedcom, treeId, false)
            }
        }

        // 3. FULL Case
        val fullTreeId = 50000
        if (Global.settings.getTree(fullTreeId) == null) {
            val title = "FULL Test Case"
            val gedcom = buildFullGedcom()
            val tree = Settings.Tree(fullTreeId, title, gedcom.people.size, 1, "I1", null, null, 0, "test-cases/", null)
            withContext(Dispatchers.Main) { Global.settings.addTree(tree) }
            TreeUtil.saveJson(gedcom, fullTreeId, false)
        }

        // 4. Religion Test Cases
        val relTreeId1 = 60000
        if (Global.settings.getTree(relTreeId1) == null) {
            val title = "Religion: Muslim deceased, Christian Wife, Muslim Son"
            val gc = buildGedcom("Wife 1, Son 1")
            gc.people.find { it.names[0].value.startsWith("Epouse") }?.addEventFact(EventFact().apply { tag = "RELI"; value = "Christianity" })
            val tree = Settings.Tree(relTreeId1, title, gc.people.size, 1, "I1", null, null, 0, "test-cases/", null)
            withContext(Dispatchers.Main) { Global.settings.addTree(tree) }
            TreeUtil.saveJson(gc, relTreeId1, false)
        }
        val relTreeId2 = 60001
        if (Global.settings.getTree(relTreeId2) == null) {
            val title = "Religion: Christian deceased, Muslim Son"
            val gc = buildGedcom("Son 1")
            gc.getPerson("I1")?.addEventFact(EventFact().apply { tag = "RELI"; value = "Christianity" })
            val tree = Settings.Tree(relTreeId2, title, gc.people.size, 1, "I1", null, null, 0, "test-cases/", null)
            withContext(Dispatchers.Main) { Global.settings.addTree(tree) }
            TreeUtil.saveJson(gc, relTreeId2, false)
        }

        val relTreeId3 = 60002
        if (Global.settings.getTree(relTreeId3) == null) {
            val title = "Religion: Christian deceased, Christian Son"
            val gc = buildGedcom("Son 1")
            gc.getPerson("I1")?.addEventFact(EventFact().apply { tag = "RELI"; value = "Christianity" })
            gc.people.find { it.names[0].value.startsWith("Fils") }?.addEventFact(EventFact().apply { tag = "RELI"; value = "Christianity" })
            val tree = Settings.Tree(relTreeId3, title, gc.people.size, 1, "I1", null, null, 0, "test-cases/", null)
            withContext(Dispatchers.Main) { Global.settings.addTree(tree) }
            TreeUtil.saveJson(gc, relTreeId3, false)
        }

        withContext(Dispatchers.Main) {
            Global.settings.save()
        }
        Log.d("TestCasesPopulator", "Population finished")
    }

    private fun buildFullGedcom(): Gedcom {
        val gc = Gedcom()
        var nextIdNum = 2
        fun nextId() = "I${nextIdNum++}"
        fun nextFamId() = "F${nextIdNum++}"

        fun createPerson(name: String, sex: String, dead: Boolean = false): Person {
            val p = Person().apply {
                id = nextId()
                addName(Name().apply { value = name })
                addEventFact(EventFact().apply { tag = "SEX"; value = sex })
                if (dead) addEventFact(EventFact().apply { tag = "DEAT"; value = "Y" })
            }
            gc.addPerson(p)
            return p
        }

        fun createFamily(husb: Person?, wife: Person?, children: List<Person> = emptyList()): Family {
            val fam = Family().apply {
                id = nextFamId()
                husb?.let { addHusband(SpouseRef().apply { ref = it.id }); it.addSpouseFamilyRef(SpouseFamilyRef().apply { ref = id }) }
                wife?.let { addWife(SpouseRef().apply { ref = it.id }); it.addSpouseFamilyRef(SpouseFamilyRef().apply { ref = id }) }
                children.forEach { 
                    addChild(ChildRef().apply { ref = it.id })
                    it.addParentFamilyRef(ParentFamilyRef().apply { ref = id })
                }
            }
            gc.addFamily(fam)
            return fam
        }

        // 1. Deceased
        val deceased = Person().apply {
            id = "I1"
            addName(Name().apply { value = "Mari (Défunt)" })
            addEventFact(EventFact().apply { tag = "SEX"; value = "M" })
            addEventFact(EventFact().apply { tag = "DEAT"; value = "Y" })
        }
        gc.addPerson(deceased)

        // 2. 4 Wives and children
        for (w in 1..4) {
            val wife = createPerson("Epouse $w", "F")
            val children = mutableListOf<Person>()
            for (s in 1..2) children.add(createPerson("Fils $s de W$w", "M"))
            for (d in 1..2) children.add(createPerson("Fille $d de W$w", "F"))
            createFamily(deceased, wife, children)

            if (w == 1) {
                // Descendants of Wife 1 (2 more generations)
                children.forEach { child ->
                    val cChildren = mutableListOf<Person>()
                    for (s2 in 1..2) cChildren.add(createPerson("Petit-fils $s2 de ${child.names[0].value}", "M"))
                    for (d2 in 1..2) cChildren.add(createPerson("Petite-fille $d2 de ${child.names[0].value}", "F"))
                    val fam = if (child.sex.isMale()) createFamily(child, null, cChildren) else createFamily(null, child, cChildren)
                    
                    cChildren.forEach { gchild ->
                        val gcChildren = mutableListOf<Person>()
                        for (s3 in 1..2) gcChildren.add(createPerson("Arrière-petit-fils $s3 de ${child.names[0].value}", "M"))
                        for (d3 in 1..2) gcChildren.add(createPerson("Arrière-petite-fille $d3 de ${child.names[0].value}", "F"))
                        if (gchild.sex.isMale()) createFamily(gchild, null, gcChildren) else createFamily(null, gchild, gcChildren)
                    }
                }
            }
        }

        // 3. Ancestors and Siblings for Husband and Wife 1
        fun buildAncestorsAndSiblings(root: Person, prefix: String) {
            // 5 generations of ancestors (paternal line)
            var current = root
            for (g in 1..5) {
                val father = createPerson("Père G$g de $prefix", "M", dead = true)
                val mother = createPerson("Mère G$g de $prefix", "F", dead = true)
                createFamily(father, mother, listOf(current))
                
                if (g == 1) {
                    // Siblings of root (at G1)
                    val siblings = mutableListOf<Person>()
                    // Full
                    for (i in 1..2) siblings.add(createPerson("Frère germain $i de $prefix", "M"))
                    for (i in 1..2) siblings.add(createPerson("Sœur germaine $i de $prefix", "F"))
                    createFamily(father, mother, siblings)
                    
                    // Consanguine
                    val otherWife = createPerson("Autre épouse du père de $prefix", "F", dead = true)
                    val consSibs = mutableListOf<Person>()
                    for (i in 1..2) consSibs.add(createPerson("Frère consanguin $i de $prefix", "M"))
                    for (i in 1..2) consSibs.add(createPerson("Sœur consanguine $i de $prefix", "F"))
                    createFamily(father, otherWife, consSibs)
                    
                    // Uterine
                    val otherHusband = createPerson("Autre mari de la mère de $prefix", "M", dead = true)
                    val uterSibs = mutableListOf<Person>()
                    for (i in 1..2) uterSibs.add(createPerson("Frère utérin $i de $prefix", "M"))
                    for (i in 1..2) uterSibs.add(createPerson("Sœur utérine $i de $prefix", "F"))
                    createFamily(otherHusband, mother, uterSibs)
                    
                    // All siblings have 2+2 on 2 generations
                    (siblings + consSibs + uterSibs).forEach { sib ->
                        val sChildren = mutableListOf<Person>()
                        for (i in 1..2) sChildren.add(createPerson("Neveu $i de $prefix (via ${sib.names[0].value})", "M"))
                        for (i in 1..2) sChildren.add(createPerson("Nièce $i de $prefix (via ${sib.names[0].value})", "F"))
                        val famS = if (sib.sex.isMale()) createFamily(sib, null, sChildren) else createFamily(null, sib, sChildren)
                        
                        sChildren.forEach { neph ->
                            val nChildren = mutableListOf<Person>()
                            for (i in 1..2) nChildren.add(createPerson("Enfant $i de ${neph.names[0].value}", "M"))
                            for (i in 1..2) nChildren.add(createPerson("Enfant $i de ${neph.names[0].value}", "F"))
                            if (neph.sex.isMale()) createFamily(neph, null, nChildren) else createFamily(null, neph, nChildren)
                        }
                    }
                }
                current = father
            }
        }

        buildAncestorsAndSiblings(deceased, "Mari")
        val wife1 = gc.people.find { it.names[0].value == "Epouse 1" }
        if (wife1 != null) buildAncestorsAndSiblings(wife1, "W1")

        gc.createIndexes()
        return gc
    }

    private fun buildGedcom(heirsDesc: String): Gedcom {
        val gc = Gedcom()
        
        val isFemale = heirsDesc.contains("Husband")
        val deceased = Person().apply {
            id = "I1"
            addName(Name().apply { value = if (isFemale) "Morte" else "Mort" })
            addEventFact(EventFact().apply { tag = "SEX"; value = if (isFemale) "F" else "M" })
        }
        gc.addPerson(deceased)

        if (heirsDesc == "(Empty)") {
            gc.createIndexes()
            return gc
        }

        val heirs = heirsDesc.split(", ").map {
            val parts = it.trim().split(" ")
            if (parts.size == 2) Pair(parts[0], parts[1].toInt()) else Pair(parts[0], 1)
        }

        var nextPersonId = 10
        fun nextId() = "I${nextPersonId++}"
        fun nextFamId() = "F${nextPersonId}"

        val fatherId = "I2"
        val motherId = "I3"
        var parentsFamily: Family? = null
        
        fun ensureParents() {
            if (gc.people.none { it.id == fatherId }) {
                val f = Person().apply {
                    id = fatherId
                    addName(Name().apply { value = "Père (Mort)" })
                    addEventFact(EventFact().apply { tag = "SEX"; value = "M" })
                    if (!heirsDesc.contains("Father")) {
                        addEventFact(EventFact().apply { tag = "DEAT"; value = "Y" })
                    } else {
                        addName(Name().apply { value = "Père 1" }) // Override if alive
                    }
                }
                val m = Person().apply {
                    id = motherId
                    addName(Name().apply { value = "Mère (Morte)" })
                    addEventFact(EventFact().apply { tag = "SEX"; value = "F" })
                    if (!heirsDesc.contains("Mother")) {
                        addEventFact(EventFact().apply { tag = "DEAT"; value = "Y" })
                    } else {
                        addName(Name().apply { value = "Mère 1" }) // Override if alive
                    }
                }
                gc.addPerson(f)
                gc.addPerson(m)
                parentsFamily = Family().apply {
                    id = "F1"
                    addHusband(SpouseRef().apply { ref = fatherId })
                    addWife(SpouseRef().apply { ref = motherId })
                    addChild(ChildRef().apply { ref = "I1" })
                }
                gc.addFamily(parentsFamily)
                deceased.addParentFamilyRef(ParentFamilyRef().apply { ref = "F1" })
            }
        }

        val spouseFamilies = mutableListOf<Family>()
        fun createSpouseFamily(spouseId: String): Family {
            val famId = nextFamId()
            val fam = Family().apply {
                id = famId
                if (isFemale) {
                    addWife(SpouseRef().apply { ref = "I1" })
                    addHusband(SpouseRef().apply { ref = spouseId })
                } else {
                    addHusband(SpouseRef().apply { ref = "I1" })
                    addWife(SpouseRef().apply { ref = spouseId })
                }
            }
            gc.addFamily(fam)
            deceased.addSpouseFamilyRef(SpouseFamilyRef().apply { ref = famId })
            gc.people.find { it.id == spouseId }?.addSpouseFamilyRef(SpouseFamilyRef().apply { ref = famId })
            spouseFamilies.add(fam)
            return fam
        }

        heirs.forEach { (type, count) ->
            for (i in 1..count) {
                val frName = translateToFrench("$type $i")
                
                when (type) {
                    "Wife", "Husband" -> {
                        val sId = nextId()
                        val spouse = Person().apply {
                            id = sId
                            addName(Name().apply { value = frName })
                            addEventFact(EventFact().apply { tag = "SEX"; value = if (type == "Wife") "F" else "M" })
                        }
                        gc.addPerson(spouse)
                        createSpouseFamily(sId)
                    }
                    "Son", "Daughter" -> {
                        val cId = nextId()
                        val child = Person().apply {
                            id = cId
                            addName(Name().apply { value = frName })
                            addEventFact(EventFact().apply { tag = "SEX"; value = if (type == "Son") "M" else "F" })
                        }
                        gc.addPerson(child)
                        if (spouseFamilies.isEmpty()) {
                            val psId = nextId()
                            val placeholderSpouse = Person().apply {
                                id = psId
                                addName(Name().apply { value = if (isFemale) "Epoux (Mort)" else "Epouse (Morte)" })
                                addEventFact(EventFact().apply { tag = "SEX"; value = if (isFemale) "M" else "F" })
                                addEventFact(EventFact().apply { tag = "DEAT"; value = "Y" })
                            }
                            gc.addPerson(placeholderSpouse)
                            createSpouseFamily(psId)
                        }
                        spouseFamilies[0].addChild(ChildRef().apply { ref = cId })
                        child.addParentFamilyRef(ParentFamilyRef().apply { ref = spouseFamilies[0].id })
                    }
                    "Father", "Mother" -> {
                        ensureParents()
                    }
                    "FullBrother", "FullSister" -> {
                        ensureParents()
                        val sId = nextId()
                        val sib = Person().apply {
                            id = sId
                            addName(Name().apply { value = frName })
                            addEventFact(EventFact().apply { tag = "SEX"; value = if (type == "FullBrother") "M" else "F" })
                        }
                        gc.addPerson(sib)
                        parentsFamily?.addChild(ChildRef().apply { ref = sId })
                        sib.addParentFamilyRef(ParentFamilyRef().apply { ref = "F1" })
                    }
                    "MaternalBrother", "MaternalSister" -> {
                        ensureParents()
                        val sId = nextId()
                        val uterineSib = Person().apply {
                            id = sId
                            addName(Name().apply { value = frName })
                            addEventFact(EventFact().apply { tag = "SEX"; value = if (type == "MaternalBrother") "M" else "F" })
                        }
                        gc.addPerson(uterineSib)
                        val uFamId = nextFamId()
                        val uterineFam = Family().apply {
                            id = uFamId
                            addWife(SpouseRef().apply { ref = motherId })
                            addChild(ChildRef().apply { ref = sId })
                        }
                        gc.addFamily(uterineFam)
                        uterineSib.addParentFamilyRef(ParentFamilyRef().apply { ref = uFamId })
                    }
                    "PaternalBrother", "PaternalSister" -> {
                        ensureParents()
                        val sId = nextId()
                        val consanguineSib = Person().apply {
                            id = sId
                            addName(Name().apply { value = frName })
                            addEventFact(EventFact().apply { tag = "SEX"; value = if (type == "PaternalBrother") "M" else "F" })
                        }
                        gc.addPerson(consanguineSib)
                        val cFamId = nextFamId()
                        val consanguineFam = Family().apply {
                            id = cFamId
                            addHusband(SpouseRef().apply { ref = fatherId })
                            addChild(ChildRef().apply { ref = sId })
                        }
                        gc.addFamily(consanguineFam)
                        consanguineSib.addParentFamilyRef(ParentFamilyRef().apply { ref = cFamId })
                    }
                    "GrandSon", "GrandDaughter" -> {
                        val childOfDeceased = gc.people.find { it.id != "I1" && it.getParentFamilyRefs().any { ref -> ref.ref in spouseFamilies.map { it.id } } }
                        val parentIdOfGrand = if (childOfDeceased != null) childOfDeceased.id else {
                            val cId = nextId()
                            val c = Person().apply {
                                id = cId
                                addName(Name().apply { value = "Fils (Mort)" })
                                addEventFact(EventFact().apply { tag = "SEX"; value = "M" })
                                addEventFact(EventFact().apply { tag = "DEAT"; value = "Y" })
                            }
                            gc.addPerson(c)
                            if (spouseFamilies.isEmpty()) {
                                val psId = nextId()
                                val ps = Person().apply { id = psId; addName(Name().apply { value = "Epouse (Morte)" }); addEventFact(EventFact().apply { tag = "SEX"; value = "F" }); addEventFact(EventFact().apply { tag = "DEAT"; value = "Y" }) }
                                gc.addPerson(ps)
                                createSpouseFamily(psId)
                            }
                            spouseFamilies[0].addChild(ChildRef().apply { ref = cId })
                            c.addParentFamilyRef(ParentFamilyRef().apply { ref = spouseFamilies[0].id })
                            cId
                        }
                        val gId = nextId()
                        val grandchild = Person().apply {
                            id = gId
                            addName(Name().apply { value = frName })
                            addEventFact(EventFact().apply { tag = "SEX"; value = if (type == "GrandSon") "M" else "F" })
                        }
                        gc.addPerson(grandchild)
                        val gFamId = nextFamId()
                        val grandFam = Family().apply {
                            id = gFamId
                            val p = gc.people.find { it.id == parentIdOfGrand }
                            if (p?.sex?.isFemale() == true) addWife(SpouseRef().apply { ref = parentIdOfGrand }) else addHusband(SpouseRef().apply { ref = parentIdOfGrand })
                            addChild(ChildRef().apply { ref = gId })
                        }
                        gc.addFamily(grandFam)
                        grandchild.addParentFamilyRef(ParentFamilyRef().apply { ref = gFamId })
                    }
                    "FullUncle" -> {
                        ensureParents()
                        val gfId = nextId()
                        val gmId = nextId()
                        val gfather = Person().apply { id = gfId; addName(Name().apply { value = "Grand-père (Mort)" }); addEventFact(EventFact().apply { tag = "SEX"; value = "M" }); addEventFact(EventFact().apply { tag = "DEAT"; value = "Y" }) }
                        val gmother = Person().apply { id = gmId; addName(Name().apply { value = "Grand-mère (Morte)" }); addEventFact(EventFact().apply { tag = "SEX"; value = "F" }); addEventFact(EventFact().apply { tag = "DEAT"; value = "Y" }) }
                        gc.addPerson(gfather)
                        gc.addPerson(gmother)
                        val gfamId = nextFamId()
                        val gfam = Family().apply { 
                            id = gfamId
                            addHusband(SpouseRef().apply { ref = gfId })
                            addWife(SpouseRef().apply { ref = gmId })
                            addChild(ChildRef().apply { ref = fatherId })
                        }
                        gc.addFamily(gfam)
                        gc.people.find { it.id == fatherId }?.addParentFamilyRef(ParentFamilyRef().apply { ref = gfamId })
                        
                        val uId = nextId()
                        val uncle = Person().apply {
                            id = uId
                            addName(Name().apply { value = frName })
                            addEventFact(EventFact().apply { tag = "SEX"; value = "M" })
                        }
                        gc.addPerson(uncle)
                        gfam.addChild(ChildRef().apply { ref = uId })
                        uncle.addParentFamilyRef(ParentFamilyRef().apply { ref = gfamId })
                    }
                    "PaternalGrandMother" -> {
                        ensureParents()
                        val pgmId = nextId()
                        val pgm = Person().apply { id = pgmId; addName(Name().apply { value = frName }); addEventFact(EventFact().apply { tag = "SEX"; value = "F" }) }
                        gc.addPerson(pgm)
                        val pgfamId = nextFamId()
                        val pgfam = Family().apply { id = pgfamId; addWife(SpouseRef().apply { ref = pgmId }); addChild(ChildRef().apply { ref = fatherId }) }
                        gc.addFamily(pgfam)
                        gc.people.find { it.id == fatherId }?.addParentFamilyRef(ParentFamilyRef().apply { ref = pgfamId })
                    }
                    "MaternalGrandMother" -> {
                        ensureParents()
                        val mgmId = nextId()
                        val mgm = Person().apply { id = mgmId; addName(Name().apply { value = frName }); addEventFact(EventFact().apply { tag = "SEX"; value = "F" }) }
                        gc.addPerson(mgm)
                        val mgfamId = nextFamId()
                        val mgfam = Family().apply { id = mgfamId; addWife(SpouseRef().apply { ref = mgmId }); addChild(ChildRef().apply { ref = motherId }) }
                        gc.addFamily(mgfam)
                        gc.people.find { it.id == motherId }?.addParentFamilyRef(ParentFamilyRef().apply { ref = mgfamId })
                    }
                    "GrandFather" -> {
                        ensureParents()
                        val gfId = nextId()
                        val gf = Person().apply { id = gfId; addName(Name().apply { value = frName }); addEventFact(EventFact().apply { tag = "SEX"; value = "M" }) }
                        gc.addPerson(gf)
                        val gffamId = nextFamId()
                        val gffam = Family().apply { id = gffamId; addHusband(SpouseRef().apply { ref = gfId }); addChild(ChildRef().apply { ref = fatherId }) }
                        gc.addFamily(gffam)
                        gc.people.find { it.id == fatherId }?.addParentFamilyRef(ParentFamilyRef().apply { ref = gffamId })
                    }
                    else -> {
                        val pId = nextId()
                        gc.addPerson(Person().apply {
                            id = pId
                            addName(Name().apply { value = frName })
                        })
                    }
                }
            }
        }

        gc.createIndexes()
        return gc
    }

    private fun translateToFrench(name: String): String {
        return name.replace("PaternalCousinsGrandSon", "Petit-fils de cousin consanguin")
            .replace("PaternalGrandMother", "Grand-mère paternelle")
            .replace("MaternalGrandMother", "Grand-mère maternelle")
            .replace("PaternalBrother", "Frère consanguin")
            .replace("PaternalSister", "Sœur consanguine")
            .replace("MaternalBrother", "Frère utérin")
            .replace("MaternalSister", "Sœur utérine")
            .replace("FullBrother", "Frère germain")
            .replace("FullSister", "Sœur germaine")
            .replace("GrandDaughter", "Petite-fille (fille du fils)")
            .replace("PaternalNephew", "Neveu consanguin")
            .replace("FullCousin", "Cousin germain")
            .replace("PaternalCousin", "Cousin consanguin")
            .replace("FullUncle", "Oncle germain")
            .replace("FullNephew", "Neveu germain")
            .replace("GrandFather", "Grand-père")
            .replace("GrandSon", "Petit-fils (fils du fils)")
            .replace("Daughter", "Fille")
            .replace("Husband", "Epoux")
            .replace("Mother", "Mère")
            .replace("Father", "Père")
            .replace("Wife", "Epouse")
            .replace("Son", "Fils")
    }
}
