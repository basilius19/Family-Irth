package app.familyirth.engine

import app.familygem.DateConverter
import app.familygem.Global
import app.familygem.U
import app.familygem.constant.Status
import org.folg.gedcom.model.EventFact
import org.folg.gedcom.model.Family
import org.folg.gedcom.model.Gedcom
import org.folg.gedcom.model.Person
import org.joda.time.LocalDate

class InheritanceCalculator(val gedcom: Gedcom) {

    enum class HeirRole {
        HUSBAND, WIFE, FATHER, MOTHER, SON, DAUGHTER, SON_DESCENDANT,
        PATERNAL_GRANDFATHER, GRANDMOTHER,
        FULL_BROTHER, FULL_SISTER, CONSANGUINE_BROTHER, CONSANGUINE_SISTER, UTERINE_BROTHER, UTERINE_SISTER,
        BROTHER_DESCENDANT, PATERNAL_UNCLE, PATERNAL_UNCLE_DESCENDANT, DISTANT_RELATIVE,
        LIBERATOR
    }

    class Heir(
        val person: Person,
        val role: HeirRole,
        val gender: String,
        val distance: Int,
        var share: Fraction = Fraction(0, 1),
        var isAsabah: Boolean = false,
        var isMahjub: Boolean = false,
        var groupId: Int = -1,
        var explanation: String = "",
        var isFull: Boolean = true,
        var isPaternal: Boolean = true,
        var isNonBlood: Boolean = false,
        var nonBloodType: String? = null,
        var branchLevel: Int = 0,
        var degree: Int = 1,
    )

    class Fraction(val numerator: Long, val denominator: Long) {
        fun add(other: Fraction): Fraction {
            val common = lcm(denominator, other.denominator)
            return Fraction(numerator * (common / denominator) + other.numerator * (common / other.denominator), common).simplify()
        }

        fun simplify(): Fraction {
            val common = gcd(numerator, denominator)
            return if (common == 0L) this else Fraction(numerator / common, denominator / common)
        }

        override fun toString(): String = if (numerator == 0L) "0" else "$numerator/$denominator"

        companion object {
            fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
            fun lcm(a: Long, b: Long): Long {
                if (a == 0L || b == 0L) return 0
                val res = (a * b) / gcd(a, b)
                return if (res < 0) Long.MAX_VALUE else res
            }
        }
    }

    enum class StepType { ASL, RADD, TASHIH }

    class CalculationStep(
        val type: StepType,
        val base: Long,
        val heirParts: Map<Person, Long>,
        var originalBase: Long = -1,
        var baseAzawjiyah: Long = -1,
        var baseArradiyah: Long = -1,
        var baseArradiyahOriginal: Long = -1,
        var partsAzawjiyah: Map<Person, Long> = emptyMap(),
        var partsArradiyah: Map<Person, Long> = emptyMap()
    )

    class CalculationResult(
        val heirs: List<HeirShare>,
        val steps: List<CalculationStep>,
        var baseAzawjiyah: Long = -1,
        var baseArradiyah: Long = -1,
        var baseArradiyahOriginal: Long = -1,
        var originalAsl: Long = -1,
        var deceasedNotMuslim: Boolean = false,
        var deceasedIsSlave: Boolean = false
    )

    class HeirShare(
        val person: Person,
        val role: HeirRole,
        val label: String,
        val partInAsl: Long,
        val finalPart: Long,
        val finalBase: Long,
        val groupId: Int,
        val explanation: String,
        var partAzawjiyah: Long = -1,
        var partArradiyah: Long = -1,
        var partInAslBeforeRadd: Long = -1,
        var isNonBlood: Boolean = false,
        var nonBloodType: String? = null
    )

    fun calculate(deceased: Person): CalculationResult {
        // Deceased religion check
        if (!isMuslim(deceased)) {
            return CalculationResult(emptyList(), emptyList()).apply { deceasedNotMuslim = true }
        }

        // Deceased freedom check
        if (isSlave(deceased)) {
            return CalculationResult(emptyList(), emptyList()).apply { deceasedIsSlave = true }
        }

        val heirs = identifyAllHeirs(deceased)

        // Heirs status check
        heirs.forEach { h ->
            if (h.isNonBlood) {
                h.isMahjub = true
                h.explanation = when (h.nonBloodType) {
                    "foster" -> "excluded_by_foster"
                    "milk" -> "excluded_by_milk"
                    "zina" -> "excluded_by_zina"
                    else -> "excluded_by_adoption"
                }
            } else if (!isMuslim(h.person)) {
                h.isMahjub = true
                h.explanation = "excluded_by_religion"
            } else if (isSlave(h.person)) {
                h.isMahjub = true
                h.explanation = "excluded_by_slavery"
            }
        }

        val hasChildren = heirs.any { (it.role == HeirRole.SON || it.role == HeirRole.DAUGHTER || it.role == HeirRole.SON_DESCENDANT) && !it.isMahjub }
        val isMushtarakah = isMushtarakah(heirs, hasChildren)

        // 1. Apply Blocking Rules
        applyExclusionRules(heirs, hasChildren)

        // 2. Initial Fixed Shares (GROUP level shares)
        assignFixedShares(heirs, hasChildren, isMushtarakah)

        // Fix: Liberator is excluded by any blood asabah
        val liberators = heirs.filter { it.role == HeirRole.LIBERATOR && !it.isMahjub }
        if (liberators.isNotEmpty()) {
            val bloodAsabah = heirs.any { it.isAsabah && it.role != HeirRole.LIBERATOR && !it.isMahjub }
            if (bloodAsabah) {
                liberators.forEach {
                    it.isMahjub = true
                    it.explanation = "mahjub_by_stronger_heir"
                }
            }
        }

        assignGroups(heirs, isMushtarakah)

        val livingHeirs = heirs.filter { !it.isMahjub }

        // Initial Asl (LCD of all denominators of fixed shares, using group collective shares)
        var originalAsl = 1L
        livingHeirs.filter { it.share.numerator > 0 }
            .groupBy { getGroupKey(it, isMushtarakah) }
            .forEach { (_, group) ->
                originalAsl = Fraction.lcm(originalAsl, group.first().share.denominator)
            }
        if (originalAsl == 0L) originalAsl = 1L

        // Calculate parts based on originalAsl
        var totalFixedPartsOnOriginalAsl = 0L
        val partsOnOriginalAsl = mutableMapOf<Person, Long>() // individual parts, but only one per group holds the total for Asl calculation
        
        livingHeirs.groupBy { getGroupKey(it, isMushtarakah) }.forEach { (_, group) ->
            val first = group.first()
            if (first.share.numerator > 0) {
                val groupPart = first.share.numerator * (originalAsl / first.share.denominator)
                totalFixedPartsOnOriginalAsl += groupPart
                // Assign total part to one representative (middle) for the base calculation logic
                val middleIndex = group.size / 2
                group.forEachIndexed { index, h ->
                    partsOnOriginalAsl[h.person] = if (index == middleIndex) groupPart else 0L
                }
            } else {
                group.forEach { h -> partsOnOriginalAsl[h.person] = 0L }
            }
        }
        val partsOnOriginalAslBeforeRadd = partsOnOriginalAsl.toMap()

        var masalahBase: Long
        val baseGroupParts = mutableMapOf<Int, Long>()
        val baseIndividualParts = mutableMapOf<Person, Long>() // For Column 3 display
        val hasAsabah = livingHeirs.any { it.isAsabah }

        var raddStep: CalculationStep? = null
        if (totalFixedPartsOnOriginalAsl > originalAsl) {
            if (Global.settings.inheritanceAwl == "ibn_abbas") {
                // Ibn Abbas view: Strict hierarchy of heirs. Those at the top take their full share, 
                // those at the bottom take the remainder or nothing.
                val sharerGroups = livingHeirs.filter { it.share.numerator > 0 }
                    .groupBy { getGroupKey(it, isMushtarakah) }
                    .toList()
                    .sortedBy { (key, _) -> 
                        when(key) {
                            "HUSBAND", "WIFE" -> 1
                            "MOTHER", "GRANDMOTHER" -> 2
                            "FATHER", "PATERNAL_GRANDFATHER" -> 3
                            "descendants" -> 4
                            "full_siblings" -> 5
                            "cons_siblings" -> 6
                            "uterine_siblings" -> 7
                            else -> 8
                        }
                    }
                
                masalahBase = originalAsl
                var remainingParts = originalAsl
                sharerGroups.forEach { (_, group) ->
                    val h = group.first()
                    val groupPartOnAsl = h.share.numerator * (originalAsl / h.share.denominator)
                    val taken = if (remainingParts >= groupPartOnAsl) groupPartOnAsl else remainingParts
                    remainingParts -= taken
                    
                    val mid = group.size / 2
                    group.forEachIndexed { idx, it -> 
                        baseIndividualParts[it.person] = if (idx == mid) taken else 0L
                    }
                }
            } else {
                // Standard Awl (increase base to sum of parts)
                masalahBase = totalFixedPartsOnOriginalAsl
                baseIndividualParts.putAll(partsOnOriginalAsl)
            }
        } else if (totalFixedPartsOnOriginalAsl < originalAsl && !hasAsabah) {
            // Radd Case
            raddStep = handleRadd(livingHeirs, isMushtarakah)
            masalahBase = raddStep.base
            baseIndividualParts.putAll(raddStep.heirParts)
        } else {
            // Normal or Asabah Case
            masalahBase = originalAsl
            baseIndividualParts.putAll(partsOnOriginalAsl)
            
            if (hasAsabah) {
                val remainingParts = originalAsl - totalFixedPartsOnOriginalAsl
                val asabahHeirs = findPriorityAsabahHeirs(livingHeirs)
                if (asabahHeirs.isNotEmpty()) {
                    val mid = asabahHeirs.size / 2
                    asabahHeirs.forEachIndexed { idx, h ->
                        baseIndividualParts[h.person] = if (idx == mid) remainingParts else 0L
                    }
                }
            }
        }

        // 4. Tashih (Individual shares)
        var totalMultiplier = 1L
        livingHeirs.groupBy { getGroupKey(it, isMushtarakah) }.forEach { (key, group) ->
            if (group.size > 1) {
                val groupTotalPart = baseIndividualParts[group.find { baseIndividualParts[it.person]!! > 0 }?.person] ?: 0L
                if (groupTotalPart > 0) {
                    val weight = getGroupWeight(group, key)
                    val g = Fraction.gcd(groupTotalPart, weight)
                    val multiplier = weight / g
                    totalMultiplier = Fraction.lcm(totalMultiplier, multiplier)
                }
            }
        }
        val finalBase = masalahBase * totalMultiplier

        val steps = mutableListOf<CalculationStep>()
        steps.add(CalculationStep(StepType.ASL, masalahBase, baseIndividualParts.toMap()).apply { originalBase = originalAsl })
        raddStep?.let { steps.add(it) }

        // Apply finalBase scale
        val finalIndividualParts = mutableMapOf<Person, Long>()
        livingHeirs.forEach { h ->
            val groupKey = getGroupKey(h, isMushtarakah)
            val group = livingHeirs.filter { getGroupKey(it, isMushtarakah) == groupKey }
            val groupTotalPart = (baseIndividualParts[group.find { baseIndividualParts[it.person]!! > 0 }?.person] ?: 0L) * totalMultiplier

            val weight = getGroupWeight(group, groupKey)
            finalIndividualParts[h.person] = if (weight > 0) {
                val individualWeight = if (groupKey != "uterine_siblings" && group.any { it.gender == "M" } && group.any { it.gender == "F" }) {
                    if (h.gender == "M") 2L else 1L
                } else 1L
                (groupTotalPart * individualWeight) / weight
            } else 0L
        }

        if (finalBase > masalahBase) {
            steps.add(CalculationStep(StepType.TASHIH, finalBase, finalIndividualParts))
        }

        val finalShares = heirs.map { h ->
            val extraExplanations = mutableListOf<String>()
            var label = when {
                h.explanation.contains("umariyyah_case") -> "1/3 residue"
                h.explanation.contains("himariyya_case") -> "1/3 mushtarakah"
                h.isNonBlood -> {
                    extraExplanations.add("gharib")
                    "gharib"
                }
                h.isMahjub -> "0"
                h.isAsabah -> {
                    if (h.share.numerator > 0) {
                        extraExplanations.add("plus_residue")
                        h.share.toString()
                    } else {
                        "reste"
                    }
                }
                else -> h.share.toString()
            }

            if (h.groupId != -1) {
                val groupKey = getGroupKey(h, isMushtarakah)
                if (groupKey != "uterine_siblings") {
                    val group = heirs.filter { it.groupId == h.groupId }
                    val hasMale = group.any { it.gender == "M" }
                    val hasFemale = group.any { it.gender == "F" }
                    if (hasMale && hasFemale) {
                        extraExplanations.add("ratio_2_1")
                    }
                }
            }

            val finalExplanation = (listOf(h.explanation) + extraExplanations)
                .filter { it.isNotEmpty() }
                .joinToString("|")

            val hs = HeirShare(
                h.person, h.role, label,
                baseIndividualParts[h.person] ?: 0L,
                finalIndividualParts[h.person] ?: 0L,
                finalBase,
                h.groupId,
                finalExplanation,
                isNonBlood = h.isNonBlood,
                nonBloodType = h.nonBloodType
            )
            hs.partInAslBeforeRadd = partsOnOriginalAslBeforeRadd[h.person] ?: 0L
            raddStep?.let {
                hs.partAzawjiyah = it.partsAzawjiyah[h.person] ?: -1L
                hs.partArradiyah = it.partsArradiyah[h.person] ?: -1L
            }
            hs
        }

        val result = CalculationResult(finalShares, steps)
        result.originalAsl = originalAsl
        raddStep?.let {
            result.baseAzawjiyah = it.baseAzawjiyah
            result.baseArradiyah = it.baseArradiyah
            result.baseArradiyahOriginal = it.baseArradiyahOriginal
        }
        return result
    }

    private fun identifyAllHeirs(deceased: Person, processedLiberators: Set<String> = emptySet()): List<Heir> {
        val heirs = mutableListOf<Heir>()
        val livingHeirIds = mutableSetOf<String>()
        val traversed = mutableSetOf<String>()
        traversed.add(deceased.id)

        val deathOfDeceased = getDeathDate(deceased)

        fun addHeir(p: Person, role: HeirRole, distance: Int, isFull: Boolean = true, isPaternal: Boolean = true, isNonBlood: Boolean = false, nonBloodType: String? = null, branchLevel: Int = 0, degree: Int = 1): Heir? {
            if (p.id !in livingHeirIds && wasAliveAt(p, deathOfDeceased)) {
                val h = Heir(p, role, getPersonSex(p), distance, isFull = isFull, isPaternal = isPaternal, isNonBlood = isNonBlood, nonBloodType = nonBloodType, branchLevel = branchLevel, degree = degree)
                heirs.add(h)
                livingHeirIds.add(p.id)
                return h
            }
            return null
        }

        // 1. Spouses
        getSpouseFamiliesRobust(deceased).forEach { fam ->
            val isMarried = Status.getStatus(fam) == Status.MARRIED
            val marriageDate = getEventDate(fam, "MARR")
            val divorceDate = getEventDate(fam, "DIV")
            
            // Check if marriage was active at death
            val wasMarriedAtDeath = if (deathOfDeceased != null) {
                (marriageDate == null || !marriageDate.isAfter(deathOfDeceased)) &&
                (divorceDate == null || divorceDate.isAfter(deathOfDeceased))
            } else true

            if (isMarried && wasMarriedAtDeath) {
                getFamilySpouses(fam).filter { it.id != deceased.id }.forEach {
                    addHeir(it, if (getPersonSex(it) == "F") HeirRole.WIFE else HeirRole.HUSBAND, 0, branchLevel = -2)
                }
            } else if (!isMarried || !wasMarriedAtDeath) {
                // Potential ex-spouses or zina partners to show as excluded
                getFamilySpouses(fam).filter { it.id != deceased.id }.forEach {
                    addHeir(it, if (getPersonSex(it) == "F") HeirRole.WIFE else HeirRole.HUSBAND, 0, branchLevel = -2, isNonBlood = true, nonBloodType = "zina")
                }
            }
        }

        // 2. Descendants (wa in nazal)
        fun collectDescendants(parent: Person, distance: Int, isNonBloodPath: Boolean = false, nonBloodTypePath: String? = null) {
            val isParentMale = getPersonSex(parent) == "M"
            getSpouseFamiliesRobust(parent).forEach { fam ->
                getFamilyChildren(fam).forEach { child ->
                    if (child.id !in traversed) {
                        traversed.add(child.id)
                        
                        val zina = isParentMale && isZina(child, fam)
                        val currentlyNonBlood = isNonBloodPath || isNonBlood(child, fam) || zina
                        val currentlyNonBloodType = if (zina) "zina" else (nonBloodTypePath ?: getNonBloodType(child, fam))
                        
                        val isMale = getPersonSex(child) == "M"
                        val role = if (distance == 1) (if (isMale) HeirRole.SON else HeirRole.DAUGHTER) else HeirRole.SON_DESCENDANT
                        addHeir(child, role, distance, isNonBlood = currentlyNonBlood, nonBloodType = currentlyNonBloodType, branchLevel = 0, degree = distance)
                        
                        if (isMale && (!wasAliveAt(child, deathOfDeceased) || !isMuslim(child) || isSlave(child))) {
                            collectDescendants(child, distance + 1, currentlyNonBlood, currentlyNonBloodType)
                        }
                    }
                }
            }
        }
        collectDescendants(deceased, 1)

        val hasMaleDescendant = heirs.any { (it.role == HeirRole.SON || (it.role == HeirRole.SON_DESCENDANT && it.gender == "M")) && isMuslim(it.person) && !isSlave(it.person) && !it.isNonBlood }

        // 3. Ascendants (wa in 'ala)
        val parentFamilies = getParentFamiliesRobust(deceased)
        val fathers = mutableListOf<Triple<Person, Boolean, String?>>()
        val mothers = mutableListOf<Triple<Person, Boolean, String?>>()
        parentFamilies.forEach { fam ->
            val zina = isZina(deceased, fam)
            val nonBlood = isNonBlood(deceased, fam) || zina
            val nonBloodType = if (zina) "zina" else getNonBloodType(deceased, fam)
            getFamilyHusbands(fam).forEach { fathers.add(Triple(it, nonBlood, nonBloodType)) }
            getFamilyWives(fam).forEach { mothers.add(Triple(it, isNonBlood(deceased, fam), getNonBloodType(deceased, fam))) }
        }

        fathers.distinctBy { it.first.id }.forEach { (f, nonBlood, nonBloodType) -> addHeir(f, HeirRole.FATHER, 1, isNonBlood = nonBlood, nonBloodType = nonBloodType, branchLevel = -1, degree = 1) }
        mothers.distinctBy { it.first.id }.forEach { (m, nonBlood, nonBloodType) -> addHeir(m, HeirRole.MOTHER, 1, isNonBlood = nonBlood, nonBloodType = nonBloodType, branchLevel = -1, degree = 1) }

        fun collectPaternalAncestors(current: Person, distance: Int, isNonBloodPath: Boolean, nonBloodTypePath: String?) {
            getParentFamiliesRobust(current).filter { U.areMarried(it) }.forEach { fam ->
                val currentlyNonBlood = isNonBloodPath || isNonBlood(current, fam)
                val currentlyNonBloodType = nonBloodTypePath ?: getNonBloodType(current, fam)
                getFamilyHusbands(fam).forEach { f ->
                    if (f.id !in traversed) {
                        traversed.add(f.id)
                        addHeir(f, HeirRole.PATERNAL_GRANDFATHER, distance, isNonBlood = currentlyNonBlood, nonBloodType = currentlyNonBloodType, branchLevel = -1, degree = distance)
                        collectPaternalAncestors(f, distance + 1, currentlyNonBlood, currentlyNonBloodType)
                    }
                }
            }
        }
        fathers.forEach { (f, nonBlood, nonBloodType) -> collectPaternalAncestors(f, 2, nonBlood, nonBloodType) }

        fun collectGrandmothers(current: Person, distance: Int, maternal: Boolean, isNonBloodPath: Boolean, nonBloodTypePath: String?) {
            getParentFamiliesRobust(current).forEach { fam ->
                val isMarried = U.areMarried(fam)
                val currentlyNonBlood = isNonBloodPath || isNonBlood(current, fam)
                val currentlyNonBloodType = nonBloodTypePath ?: getNonBloodType(current, fam)
                getFamilyWives(fam).forEach { m ->
                    if (m.id !in traversed) {
                        if (maternal || isMarried) {
                            traversed.add(m.id)
                            addHeir(m, HeirRole.GRANDMOTHER, distance, isPaternal = !maternal, isNonBlood = currentlyNonBlood, nonBloodType = currentlyNonBloodType, branchLevel = -1, degree = distance)
                            collectGrandmothers(m, distance + 1, maternal, currentlyNonBlood, currentlyNonBloodType)
                        }
                    }
                }
                getFamilyHusbands(fam).forEach { f ->
                    if (f.id !in traversed) {
                        if (!maternal && isMarried) {
                            traversed.add(f.id)
                            collectGrandmothers(f, distance + 1, maternal, currentlyNonBlood, currentlyNonBloodType)
                        }
                    }
                }
            }
        }
        mothers.forEach { (m, nonBlood, nonBloodType) -> collectGrandmothers(m, distance = 2, maternal = true, isNonBloodPath = nonBlood, nonBloodTypePath = nonBloodType) }
        fathers.forEach { (f, nonBlood, nonBloodType) -> collectGrandmothers(f, distance = 2, maternal = false, isNonBloodPath = nonBlood, nonBloodTypePath = nonBloodType) }

        // 4. Collaterals
        val siblings = mutableSetOf<Triple<Person, Boolean, String?>>() // Person, isNonBloodFromFather, nonBloodType
        fathers.forEach { (p, nonBlood, nonBloodType) ->
            val isFather = getPersonSex(p) == "M"
            getSpouseFamiliesRobust(p).forEach { fam ->
                if (!isFather || U.areMarried(fam)) {
                    getFamilyChildren(fam).filter { it.id != deceased.id }.forEach { child ->
                        val existing = siblings.find { it.first.id == child.id }
                        if (existing != null) {
                            siblings.remove(existing)
                            siblings.add(Triple(child, existing.second || nonBlood, existing.third ?: nonBloodType))
                        } else {
                            siblings.add(Triple(child, nonBlood, nonBloodType))
                        }
                    }
                }
            }
        }
        mothers.forEach { (p, nonBlood, nonBloodType) ->
            getSpouseFamiliesRobust(p).forEach { fam ->
                getFamilyChildren(fam).filter { it.id != deceased.id }.forEach { child ->
                    val existing = siblings.find { it.first.id == child.id }
                    if (existing != null) {
                        siblings.remove(existing)
                        siblings.add(Triple(child, existing.second, existing.third ?: nonBloodType))
                    } else {
                        siblings.add(Triple(child, false, nonBloodType))
                    }
                }
            }
        }

        siblings.filter { wasAliveAt(it.first, deathOfDeceased) }.forEach { (s, nonBloodF, nonBloodTypeM) ->
            val sParentFams = getParentFamiliesRobust(s)
            val sFathers = sParentFams.filter { U.areMarried(it) }.flatMap { getFamilyHusbands(it) }
            val sMothers = sParentFams.flatMap { getFamilyWives(it) }
            
            val isFullSib = fathers.any { it.first in sFathers } && mothers.any { it.first in sMothers }
            val isConsSib = fathers.any { it.first in sFathers } && mothers.none { it.first in sMothers }
            val isUterineSib = mothers.any { it.first in sMothers } && (fathers.isEmpty() || fathers.none { it.first in sFathers })

            var nonBloodType: String? = null
            val isNonBloodRelation = when {
                isFullSib -> {
                    val f = fathers.find { it.first in sFathers }
                    val m = mothers.find { it.first in sMothers }
                    val fNonBlood = f?.second == true
                    val mNonBlood = m?.second == true
                    val sNonBlood = sParentFams.any { fam -> 
                        (getFamilyHusbands(fam).any { it.id == f?.first?.id } || getFamilyWives(fam).any { it.id == m?.first?.id }) && (isNonBlood(s, fam) || isZina(s, fam))
                    }
                    if (fNonBlood) nonBloodType = f?.third
                    else if (mNonBlood) nonBloodType = m?.third
                    else if (sNonBlood) nonBloodType = if (sParentFams.any { isZina(s, it) }) "zina" else getNonBloodType(s, sParentFams.first { isNonBlood(s, it) })
                    fNonBlood || mNonBlood || sNonBlood
                }
                isConsSib -> {
                    val f = fathers.find { it.first in sFathers }
                    val fNonBlood = f?.second == true
                    val sNonBlood = sParentFams.any { fam -> getFamilyHusbands(fam).any { it.id == f?.first?.id } && (isNonBlood(s, fam) || isZina(s, fam)) }
                    if (fNonBlood) nonBloodType = f?.third
                    else if (sNonBlood) nonBloodType = if (sParentFams.any { isZina(s, it) }) "zina" else getNonBloodType(s, sParentFams.first { isNonBlood(s, it) })
                    fNonBlood || sNonBlood
                }
                isUterineSib -> {
                    val m = mothers.find { it.first in sMothers }
                    val mNonBlood = m?.second == true
                    val sNonBlood = sParentFams.any { fam -> getFamilyWives(fam).any { it.id == m?.first?.id } && (isNonBlood(s, fam) || isZina(s, fam)) }
                    if (mNonBlood) nonBloodType = m?.third
                    else if (sNonBlood) nonBloodType = if (sParentFams.any { isZina(s, it) }) "zina" else getNonBloodType(s, sParentFams.first { isNonBlood(s, it) })
                    mNonBlood || sNonBlood
                }
                else -> false
            }

            val sSex = getPersonSex(s)
            val role = when {
                isFullSib -> if (sSex == "F") HeirRole.FULL_SISTER else HeirRole.FULL_BROTHER
                isConsSib -> if (sSex == "F") HeirRole.CONSANGUINE_SISTER else HeirRole.CONSANGUINE_BROTHER
                isUterineSib -> if (sSex == "F") HeirRole.UTERINE_SISTER else HeirRole.UTERINE_BROTHER
                else -> null
            }
            
            role?.let {
                addHeir(s, it, 1, isFull = (it == HeirRole.FULL_BROTHER || it == HeirRole.FULL_SISTER), isNonBlood = isNonBloodRelation, nonBloodType = nonBloodType, branchLevel = 1, degree = 1)
            }
        }

        siblings.forEach { (s, nonBloodF, nonBloodTypeM) ->
            if (s.id !in traversed) {
                traversed.add(s.id)
                val sParentFams = getParentFamiliesRobust(s)
                val sFathers = sParentFams.filter { U.areMarried(it) }.flatMap { getFamilyHusbands(it) }
                val sMothers = sParentFams.flatMap { getFamilyWives(it) }
                
                val isFull = fathers.any { it.first in sFathers } && mothers.any { it.first in sMothers }
                val isCons = fathers.any { it.first in sFathers } && mothers.none { it.first in sMothers }
                
                if (isFull || isCons) {
                    val f = fathers.find { it.first in sFathers }
                    val isNonBloodRelation = f?.second == true
                    val nonBloodType = f?.third
                    fun collectBroDesc(parent: Person, dist: Int, isNonBloodPath: Boolean, nonBloodTypePath: String?) {
                        val isParMale = getPersonSex(parent) == "M"
                        getSpouseFamiliesRobust(parent).forEach { fam ->
                            if (!isParMale || U.areMarried(fam)) {
                                getFamilyChildren(fam).forEach { child ->
                                    if (child.id !in traversed) {
                                        traversed.add(child.id)
                                        val zina = getPersonSex(parent) == "M" && isZina(child, fam)
                                        val currentlyNonBlood = isNonBloodPath || isNonBlood(child, fam) || zina
                                        val currentlyNonBloodType = if (zina) "zina" else (nonBloodTypePath ?: getNonBloodType(child, fam))
                                        if (getPersonSex(child) == "M") {
                                            addHeir(child, HeirRole.BROTHER_DESCENDANT, dist, isFull = isFull, isNonBlood = currentlyNonBlood, nonBloodType = currentlyNonBloodType, branchLevel = 1, degree = dist)
                                            if (!wasAliveAt(child, deathOfDeceased) || !isMuslim(child) || isSlave(child)) collectBroDesc(child, dist + 1, currentlyNonBlood, currentlyNonBloodType)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    collectBroDesc(s, 2, isNonBloodRelation, nonBloodType)
                }
            }
        }

        val unclesAncestorsTraversed = mutableSetOf<String>()
        fun collectUnclesRecursive(ancestor: Person, branchLevel: Int, isNonBloodPath: Boolean, nonBloodTypePath: String?) {
            if (ancestor.id in unclesAncestorsTraversed) return
            unclesAncestorsTraversed.add(ancestor.id)

            val parentFams = getParentFamiliesRobust(ancestor)
            val afs = mutableListOf<Triple<Person, Boolean, String?>>()
            val ams = mutableListOf<Triple<Person, Boolean, String?>>()
            parentFams.forEach { fam ->
                val zina = isZina(ancestor, fam)
                val nonBlood = isNonBloodPath || isNonBlood(ancestor, fam) || zina
                val nonBloodType = if (zina) "zina" else (nonBloodTypePath ?: getNonBloodType(ancestor, fam))
                getFamilyHusbands(fam).filter { U.areMarried(fam) }.forEach { afs.add(Triple(it, nonBlood, nonBloodType)) }
                getFamilyWives(fam).forEach { ams.add(Triple(it, nonBlood, nonBloodType)) }
            }
            
            (afs + ams).forEach { (p, pNonBlood, pNonBloodType) ->
                val isParMale = getPersonSex(p) == "M"
                getSpouseFamiliesRobust(p).forEach { fam ->
                    if (!isParMale || U.areMarried(fam)) {
                        getFamilyChildren(fam).filter { it.id != ancestor.id }.forEach { u ->
                            if (u.id !in traversed) {
                                traversed.add(u.id)
                                val isM = getPersonSex(u) == "M"
                                if (isM) {
                                    val uParentFams = getParentFamiliesRobust(u)
                                    val uFathers = uParentFams.filter { U.areMarried(it) }.flatMap { getFamilyHusbands(it) }
                                    val uMothers = uParentFams.flatMap { getFamilyWives(it) }
                                    
                                    val isFull = afs.any { it.first in uFathers } && ams.any { it.first in uMothers }
                                    val isPaternal = afs.any { it.first in uFathers }
                                    if (isPaternal) {
                                        val uZina = isZina(u, fam)
                                        val uNonBlood = pNonBlood || isNonBlood(u, fam) || uZina
                                        val uNonBloodType = if (uZina) "zina" else (pNonBloodType ?: getNonBloodType(u, fam))
                                        addHeir(u, HeirRole.PATERNAL_UNCLE, branchLevel, isFull = isFull, isNonBlood = uNonBlood, nonBloodType = uNonBloodType, branchLevel = branchLevel, degree = 1)
                                        if (!wasAliveAt(u, deathOfDeceased) || !isMuslim(u) || isSlave(u)) {
                                            fun collectUncleDesc(par: Person, d: Int, isAdPath: Boolean, adType: String?) {
                                                val isPmale = getPersonSex(par) == "M"
                                                getSpouseFamiliesRobust(par).forEach { f2 ->
                                                    if (!isPmale || U.areMarried(f2)) {
                                                        getFamilyChildren(f2).forEach { child ->
                                                            if (child.id !in traversed) {
                                                                traversed.add(child.id)
                                                                val childZina = isPmale && isZina(child, f2)
                                                                val curNonBlood = isAdPath || isNonBlood(child, f2) || childZina
                                                                val curNonBloodType = if (childZina) "zina" else (adType ?: getNonBloodType(child, f2))
                                                                if (getPersonSex(child) == "M") {
                                                                    addHeir(child, HeirRole.PATERNAL_UNCLE_DESCENDANT, d, isFull = isFull, isNonBlood = curNonBlood, nonBloodType = curNonBloodType, branchLevel = branchLevel, degree = d)
                                                                    if (!wasAliveAt(child, deathOfDeceased) || !isMuslim(child) || isSlave(child)) collectUncleDesc(child, d + 1, curNonBlood, curNonBloodType)
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            collectUncleDesc(u, 2, uNonBlood, uNonBloodType)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            afs.forEach { (af, nonBlood, nonBloodType) -> collectUnclesRecursive(af, branchLevel + 1, nonBlood, nonBloodType) }
        }
        fathers.forEach { (f, nonBlood, nonBloodType) -> collectUnclesRecursive(f, 2, nonBlood, nonBloodType) }


        // 5. Al-Walaa (Liberator)
        val freedom = deceased.eventsFacts.find { it.tag == "_FREE" }?.value
        if (freedom != null && freedom.equals("mou3taq", ignoreCase = true)) {
            val liberatorRef = deceased.eventsFacts.find { it.tag == "_LIBERATOR" }?.value
            if (liberatorRef != null) {
                val liberatorId = if (liberatorRef.startsWith("@")) liberatorRef.substring(1, liberatorRef.length - 1) else liberatorRef
                val liberator = gedcom.getPerson(liberatorId)
                if (liberator != null && liberator.id !in processedLiberators) {
                    val heirsOfLiberator = findLivingLiberatorHeirsWithDetails(liberator, processedLiberators + deceased.id)
                    heirsOfLiberator.forEach { (heirPerson, isAgnate) ->
                        val h = addHeir(heirPerson, HeirRole.LIBERATOR, 0)
                        h?.explanation = if (isAgnate) "liberator_agnate" else "liberator_explanation"
                    }
                }
            }
        }

        return heirs
    }

    private fun findLivingLiberatorHeirsWithDetails(liberator: Person, processedLiberators: Set<String>): List<Pair<Person, Boolean>> {
        if (!U.isDead(liberator) && isMuslim(liberator) && !isSlave(liberator)) return listOf(Pair(liberator, false))

        // If liberator is dead, his male 'asaba binafsihi inherit.
        val heirs = identifyAllHeirs(liberator, processedLiberators)
        val hasChildren = heirs.any { (it.role == HeirRole.SON || it.role == HeirRole.DAUGHTER || it.role == HeirRole.SON_DESCENDANT) && !it.isMahjub }
        applyExclusionRules(heirs, hasChildren)
        assignFixedShares(heirs, hasChildren, false)
        
        return findPriorityMaleAgnates(heirs).map { Pair(it.person, true) }
    }

    private fun findPriorityMaleAgnates(heirs: List<Heir>): List<Heir> {
        return getPriorityAgnates(heirs.filter { !it.isMahjub && it.isAsabah && (it.gender == "M" || it.role == HeirRole.LIBERATOR) })
    }

    private fun getPriorityAgnates(candidates: List<Heir>): List<Heir> {
        if (candidates.isEmpty()) return emptyList()

        // 1. Descendants (Branch 0)
        val branch0 = candidates.filter { it.branchLevel == 0 }.sortedBy { it.degree }
        if (branch0.isNotEmpty()) {
            val minDeg = branch0.first().degree
            return branch0.filter { it.degree == minDeg }
        }

        // 2. Direct Paternal Ascendants (Branch -1)
        val branchMinus1 = candidates.filter { it.branchLevel == -1 }.sortedBy { it.degree }
        if (branchMinus1.isNotEmpty()) {
            val minDeg = branchMinus1.first().degree
            return branchMinus1.filter { it.degree == minDeg }
        }

        // 3. Collaterals - remonter par ancêtre paternel
        val maxBranch = candidates.maxOfOrNull { it.branchLevel } ?: 0
        for (b in 1..maxBranch) {
            val branchHeirs = candidates.filter { it.branchLevel == b }.sortedBy { it.degree }
            if (branchHeirs.isNotEmpty()) {
                val minDeg = branchHeirs.first().degree
                val sameDeg = branchHeirs.filter { it.degree == minDeg }
                val fulls = sameDeg.filter { it.isFull }
                if (fulls.isNotEmpty()) return fulls
                return sameDeg
            }
        }

        // 4. Liberator
        val liberators = candidates.filter { it.role == HeirRole.LIBERATOR }
        if (liberators.isNotEmpty()) return liberators

        return emptyList()
    }

    private fun applyExclusionRules(heirs: List<Heir>, hasChildren: Boolean) {
        val son = heirs.find { it.role == HeirRole.SON && !it.isMahjub }
        val grandsons = heirs.filter { it.role == HeirRole.SON_DESCENDANT && it.gender == "M" && !it.isMahjub }
        val father = heirs.find { it.role == HeirRole.FATHER && !it.isMahjub }
        val mother = heirs.find { it.role == HeirRole.MOTHER && !it.isMahjub }
        val fb = heirs.find { it.role == HeirRole.FULL_BROTHER && !it.isMahjub }
        val hasMaleDescendant = son != null || grandsons.isNotEmpty()

        heirs.forEach { h ->
            when (h.role) {
                HeirRole.SON_DESCENDANT -> {
                    if (son != null) { h.isMahjub = true; h.explanation = "mahjub_by_son" }
                    else if (grandsons.any { it.distance < h.distance }) { h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir" }
                    else if (h.gender == "F") {
                        val daughtersCount = heirs.count { it.role == HeirRole.DAUGHTER && !it.isMahjub }
                        val hasGrandsonAtOrBelow = heirs.any { it.role == HeirRole.SON_DESCENDANT && it.gender == "M" && it.distance >= h.distance && !it.isMahjub }
                        if (daughtersCount >= 2 && !hasGrandsonAtOrBelow) {
                            h.isMahjub = true; h.explanation = "mahjub_by_exclusion_rules"
                        }
                    }
                }
                HeirRole.PATERNAL_GRANDFATHER -> {
                    if (father != null) { h.isMahjub = true; h.explanation = "mahjub_by_father" }
                    else if (heirs.any { it.role == HeirRole.PATERNAL_GRANDFATHER && it.distance < h.distance && !it.isMahjub }) {
                        h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                    }
                }
                HeirRole.GRANDMOTHER -> {
                    if (mother != null) { h.isMahjub = true; h.explanation = "mahjub_by_mother" }
                    else if (h.isPaternal && father != null) { h.isMahjub = true; h.explanation = "mahjub_by_father" }
                    else if (heirs.any { it.role == HeirRole.GRANDMOTHER && it.distance < h.distance && !it.isMahjub }) {
                        h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                    }
                }
                HeirRole.FULL_BROTHER, HeirRole.FULL_SISTER, HeirRole.CONSANGUINE_BROTHER, HeirRole.CONSANGUINE_SISTER, HeirRole.UTERINE_BROTHER, HeirRole.UTERINE_SISTER -> {
                    if (hasMaleDescendant || father != null || heirs.any { it.role == HeirRole.PATERNAL_GRANDFATHER && !it.isMahjub }) { h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir" }
                    
                    if (h.role in listOf(HeirRole.CONSANGUINE_BROTHER, HeirRole.CONSANGUINE_SISTER)) {
                        if (fb != null) { h.isMahjub = true; h.explanation = "mahjub_by_full_brother" }
                        val fullSistersCount = heirs.count { it.role == HeirRole.FULL_SISTER && !it.isMahjub }
                        val hasConsBrother = heirs.any { it.role == HeirRole.CONSANGUINE_BROTHER && !it.isMahjub }
                        val hasFullSisterAsabahWithDaughter = heirs.any { it.role == HeirRole.FULL_SISTER && it.isAsabah && !it.isMahjub }
                        
                        if (fullSistersCount >= 2 && !hasConsBrother && h.role == HeirRole.CONSANGUINE_SISTER) {
                            h.isMahjub = true; h.explanation = "mahjub_by_exclusion_rules"
                        }
                        if (hasFullSisterAsabahWithDaughter) {
                            h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                        }
                    }
                    if (h.role in listOf(HeirRole.UTERINE_BROTHER, HeirRole.UTERINE_SISTER)) {
                        if (hasChildren || heirs.any { it.role == HeirRole.PATERNAL_GRANDFATHER && !it.isMahjub }) {
                            h.isMahjub = true; h.explanation = "mahjub_by_ascendants_descendants"
                        }
                    }
                }
                HeirRole.BROTHER_DESCENDANT -> {
                    if (hasMaleDescendant || father != null || heirs.any { it.role == HeirRole.PATERNAL_GRANDFATHER && !it.isMahjub } || fb != null || heirs.any { it.role == HeirRole.CONSANGUINE_BROTHER && !it.isMahjub } || heirs.any { it.role == HeirRole.BROTHER_DESCENDANT && !it.isMahjub }) {
                        h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                    } else {
                        val closer = heirs.filter { it.role == HeirRole.BROTHER_DESCENDANT && !it.isMahjub }
                        if (closer.any { it.distance < h.distance }) {
                            h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                        } else if (!h.isFull && closer.any { it.distance == h.distance && it.isFull }) {
                            h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                        }
                    }
                }
                HeirRole.PATERNAL_UNCLE -> {
                    if (hasMaleDescendant || father != null || heirs.any { it.role == HeirRole.PATERNAL_GRANDFATHER && !it.isMahjub } || fb != null || heirs.any { it.role == HeirRole.CONSANGUINE_BROTHER && !it.isMahjub } || heirs.any { it.role == HeirRole.BROTHER_DESCENDANT && !it.isMahjub }) {
                        h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                    } else {
                        val others = heirs.filter { it.role == HeirRole.PATERNAL_UNCLE && !it.isMahjub }
                        if (others.any { it.distance < h.distance }) {
                            h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                        } else if (!h.isFull && others.any { it.distance == h.distance && it.isFull }) {
                            h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                        }
                    }
                }
                HeirRole.PATERNAL_UNCLE_DESCENDANT -> {
                    if (hasMaleDescendant || father != null || heirs.any { it.role == HeirRole.PATERNAL_GRANDFATHER && !it.isMahjub } || fb != null || heirs.any { it.role == HeirRole.CONSANGUINE_BROTHER && !it.isMahjub } || heirs.any { it.role == HeirRole.BROTHER_DESCENDANT && !it.isMahjub } || heirs.any { it.role == HeirRole.PATERNAL_UNCLE && !it.isMahjub }) {
                        h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                    } else {
                        val others = heirs.filter { it.role == HeirRole.PATERNAL_UNCLE_DESCENDANT && !it.isMahjub }
                        if (others.any { it.distance < h.distance }) {
                            h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                        } else if (!h.isFull && others.any { it.distance == h.distance && it.isFull }) {
                            h.isMahjub = true; h.explanation = "mahjub_by_stronger_heir"
                        }
                    }
                }
                else -> {}
            }
        }
    }

    private fun assignFixedShares(heirs: List<Heir>, hasChildren: Boolean, isMushtarakah: Boolean) {
        val hasMaleDesc = heirs.any { (it.role == HeirRole.SON || (it.role == HeirRole.SON_DESCENDANT && it.gender == "M")) && !it.isMahjub }
        val sibCount = heirs.count { !it.isMahjub && it.role in listOf(HeirRole.FULL_BROTHER, HeirRole.FULL_SISTER, HeirRole.CONSANGUINE_BROTHER, HeirRole.CONSANGUINE_SISTER, HeirRole.UTERINE_BROTHER, HeirRole.UTERINE_SISTER) }

        heirs.filter { !it.isMahjub }.forEach { h ->
            when (h.role) {
                HeirRole.HUSBAND -> h.share = if (hasChildren) Fraction(1, 4) else Fraction(1, 2)
                HeirRole.WIFE -> {
                    val totalShare = if (hasChildren) Fraction(1, 8) else Fraction(1, 4)
                    h.share = totalShare
                    h.explanation = if (hasChildren) "wife_with_children" else "wife_no_children"
                }
                HeirRole.MOTHER -> {
                    val spouse = heirs.find { (it.role == HeirRole.HUSBAND || it.role == HeirRole.WIFE) && !it.isMahjub }
                    val fatherHeir = heirs.find { it.role == HeirRole.FATHER && !it.isMahjub }
                    val isOmariyatayn = spouse != null && fatherHeir != null && !hasChildren && sibCount < 2
                    if (isOmariyatayn && Global.settings.inheritanceOmariyatayn != "ibn_abbas") {
                        val spouseShare = if (spouse.role == HeirRole.HUSBAND) Fraction(1, 2) else Fraction(1, 4)
                        val remaining = spouseShare.denominator - spouseShare.numerator
                        h.share = Fraction(remaining, spouseShare.denominator * 3).simplify()
                        h.explanation = "umariyyah_case"
                        // Set a special label for the UI to translate
                        // h.branchLevel = -10 // Hack or just use explanation to detect?
                    } else {
                        h.share = if (hasChildren || sibCount >= 2) Fraction(1, 6) else Fraction(1, 3)
                        h.explanation = if (hasChildren || sibCount >= 2) "mother_1_6" else "mother_1_3"
                    }
                }
                HeirRole.FATHER -> {
                    if (hasMaleDesc) {
                        h.share = Fraction(1, 6)
                        h.explanation = "father_with_son"
                    } else if (hasChildren) {
                        h.share = Fraction(1, 6)
                        h.isAsabah = true
                        h.explanation = "father_with_daughter"
                    } else {
                        h.isAsabah = true
                        h.explanation = "father_asabah"
                    }
                }
                HeirRole.DAUGHTER -> {
                    if (heirs.none { it.role == HeirRole.SON && !it.isMahjub }) {
                        val count = heirs.count { it.role == HeirRole.DAUGHTER && !it.isMahjub }
                        val totalShare = if (count == 1) Fraction(1, 2) else Fraction(2, 3)
                        h.share = totalShare
                        h.explanation = if (count == 1) "daughter_1_2" else "daughters_2_3"
                    } else {
                        h.isAsabah = true
                        h.explanation = "daughter_with_son"
                    }
                }
                HeirRole.SON -> {
                    h.isAsabah = true
                    h.explanation = "son_asabah"
                }
                HeirRole.SON_DESCENDANT -> {
                    if (h.gender == "M") h.isAsabah = true
                    else {
                        val son = heirs.find { it.role == HeirRole.SON && !it.isMahjub }
                        if (son == null) {
                            val sisters = heirs.count { it.role == HeirRole.DAUGHTER && !it.isMahjub }
                            val grandsonsSameLevel = heirs.count { it.role == HeirRole.SON_DESCENDANT && it.gender == "M" && it.distance == h.distance && !it.isMahjub }
                            val grandsonsLowerLevel = heirs.count { it.role == HeirRole.SON_DESCENDANT && it.gender == "M" && it.distance > h.distance && !it.isMahjub }

                            if (grandsonsSameLevel > 0 || (sisters >= 2 && grandsonsLowerLevel > 0)) {
                                h.isAsabah = true
                                if (sisters >= 2) h.explanation = "ibn_mubarak"
                            } else if (sisters == 0) {
                                val granddaughtersCount = heirs.count { it.role == HeirRole.SON_DESCENDANT && it.gender == "F" && it.distance == h.distance && !it.isMahjub }
                                val totalShare = if (granddaughtersCount == 1) Fraction(1, 2) else Fraction(2, 3)
                                h.share = totalShare
                            } else if (sisters == 1) {
                                h.share = Fraction(1, 6)
                            }
                        }
                    }
                }
                HeirRole.UTERINE_BROTHER, HeirRole.UTERINE_SISTER -> {
                    val uterineCount = heirs.count { (it.role == HeirRole.UTERINE_BROTHER || it.role == HeirRole.UTERINE_SISTER) && !it.isMahjub }
                    val fullSibs = heirs.filter { (it.role == HeirRole.FULL_BROTHER || it.role == HeirRole.FULL_SISTER) && !it.isMahjub }
                    
                    val count = if (isMushtarakah) uterineCount + fullSibs.size else uterineCount
                    val totalShare = if (count == 1) Fraction(1, 6) else Fraction(1, 3)
                    h.share = totalShare
                    if (isMushtarakah) h.explanation = "himariyya_case"
                }
                HeirRole.FULL_SISTER -> {
                    val brothers = heirs.filter { it.role == HeirRole.FULL_BROTHER && !it.isMahjub }
                    if (isMushtarakah) {
                        h.share = Fraction(1, 3)
                        h.explanation = "himariyya_case"
                    } else if (brothers.isNotEmpty()) h.isAsabah = true
                    else if (hasChildren && heirs.none { (it.role == HeirRole.SON || (it.role == HeirRole.SON_DESCENDANT && it.gender == "M")) && !it.isMahjub }) h.isAsabah = true
                    else {
                        val count = heirs.count { it.role == HeirRole.FULL_SISTER && !it.isMahjub }
                        val totalShare = if (count == 1) Fraction(1, 2) else Fraction(2, 3)
                        h.share = totalShare
                    }
                }
                HeirRole.FULL_BROTHER -> {
                    if (isMushtarakah) {
                        h.share = Fraction(1, 3)
                        h.explanation = "himariyya_case"
                    } else {
                        h.isAsabah = true
                    }
                }
                HeirRole.CONSANGUINE_SISTER -> {
                    val consBrothers = heirs.filter { it.role == HeirRole.CONSANGUINE_BROTHER && !it.isMahjub }
                    if (consBrothers.isNotEmpty()) {
                        h.isAsabah = true
                        val fullSisters = heirs.count { it.role == HeirRole.FULL_SISTER && !it.isMahjub }
                        if (fullSisters >= 2) h.explanation = "akh_mubarak"
                    }
                    else if (hasChildren && heirs.none { (it.role == HeirRole.SON || (it.role == HeirRole.SON_DESCENDANT && it.gender == "M")) && !it.isMahjub }) h.isAsabah = true
                    else {
                        val fullSisters = heirs.count { it.role == HeirRole.FULL_SISTER && !it.isMahjub }
                        val count = heirs.count { it.role == HeirRole.CONSANGUINE_SISTER && !it.isMahjub }
                        if (fullSisters == 0) {
                            val totalShare = if (count == 1) Fraction(1, 2) else Fraction(2, 3)
                            h.share = totalShare
                        } else if (fullSisters == 1) {
                            h.share = Fraction(1, 6)
                        }
                    }
                }
                HeirRole.CONSANGUINE_BROTHER -> h.isAsabah = true
                HeirRole.GRANDMOTHER -> {
                    h.share = Fraction(1, 6)
                }
                HeirRole.PATERNAL_GRANDFATHER -> {
                    if (hasMaleDesc) h.share = Fraction(1, 6)
                    else if (hasChildren) { h.share = Fraction(1, 6); h.isAsabah = true }
                    else h.isAsabah = true
                }
                HeirRole.LIBERATOR -> {
                    h.isAsabah = true
                }
                else -> { if (getPersonSex(h.person) == "M") h.isAsabah = true }
            }
        }
    }

    private fun findPriorityAsabahHeirs(heirs: List<Heir>): List<Heir> {
        return getPriorityAgnates(heirs.filter { !it.isMahjub && it.isAsabah })
    }

    private fun handleRadd(heirs: List<Heir>, isMushtarakah: Boolean): CalculationStep {
        val spouses = heirs.filter { !it.isMahjub && (it.role == HeirRole.HUSBAND || it.role == HeirRole.WIFE) }
        val others = heirs.filter { !it.isMahjub && it.share.numerator > 0 && it.role != HeirRole.HUSBAND && it.role != HeirRole.WIFE }

        if (Global.settings.inheritanceRadd == "uthman") {
            val allRaddHeirs = heirs.filter { !it.isMahjub && it.share.numerator > 0 }
            if (allRaddHeirs.isEmpty()) return CalculationStep(StepType.RADD, 1, emptyMap())
            
            val groupedRadd = allRaddHeirs.groupBy { getGroupKey(it, isMushtarakah) }
            val common = groupedRadd.values.fold(1L) { acc, group -> Fraction.lcm(acc, group.first().share.denominator) }
            val newBase = groupedRadd.values.sumOf { it.first().share.numerator * (common / it.first().share.denominator) }
            if (newBase == 0L) return CalculationStep(StepType.RADD, 1, emptyMap())

            val parts = mutableMapOf<Person, Long>()
            groupedRadd.forEach { (_, group) ->
                val groupPart = group.first().share.numerator * (common / group.first().share.denominator)
                val middleIndex = group.size / 2
                group.forEachIndexed { index, h ->
                    parts[h.person] = if (index == middleIndex) groupPart else 0L
                }
            }
            return CalculationStep(StepType.RADD, newBase, parts)
        }

        if (spouses.isEmpty()) {
            if (others.isEmpty()) return CalculationStep(StepType.RADD, 1, emptyMap())
            val groupedOthers = others.groupBy { getGroupKey(it, isMushtarakah) }
            val common = groupedOthers.values.fold(1L) { acc, group -> Fraction.lcm(acc, group.first().share.denominator) }
            val newBase = groupedOthers.values.sumOf { it.first().share.numerator * (common / it.first().share.denominator) }
            if (newBase == 0L) return CalculationStep(StepType.RADD, 1, emptyMap())
            
            val parts = mutableMapOf<Person, Long>()
            groupedOthers.forEach { (_, group) ->
                val groupPart = group.first().share.numerator * (common / group.first().share.denominator)
                val middleIndex = group.size / 2
                group.forEachIndexed { index, h ->
                    parts[h.person] = if (index == middleIndex) groupPart else 0L
                }
            }
            return CalculationStep(StepType.RADD, newBase, parts)
        } else {
            val groupedSpouses = spouses.groupBy { it.role }
            val totalSpouseShare = groupedSpouses.values.fold(Fraction(0, 1)) { acc, group -> acc.add(group.first().share) }.simplify()
            val groupedOthers = others.groupBy { getGroupKey(it, isMushtarakah) }
            val isSimpleRadd = groupedOthers.size == 1

            if (isSimpleRadd) {
                val base = totalSpouseShare.denominator
                val spousePart = totalSpouseShare.numerator
                val otherPart = base - spousePart
                
                val parts = mutableMapOf<Person, Long>()
                groupedSpouses.forEach { (_, group) ->
                    val groupPart = group.first().share.numerator * (base / group.first().share.denominator)
                    val middleIndex = group.size / 2
                    group.forEachIndexed { index, s ->
                        parts[s.person] = if (index == middleIndex) groupPart else 0L
                    }
                }
                groupedOthers.forEach { (_, group) ->
                    val middleIndex = group.size / 2
                    group.forEachIndexed { index, o ->
                        parts[o.person] = if (index == middleIndex) otherPart else 0L
                        if (o.explanation.isEmpty()) o.explanation = "fardan_wa_raddan"
                        else o.explanation += "|fardan_wa_raddan"
                    }
                }
                return CalculationStep(StepType.RADD, base, parts)
            }

            if (others.isEmpty()) {
                // Fardan wa raddan for spouse when no other heirs
                val parts = mutableMapOf<Person, Long>()
                spouses.forEach { 
                    if (it.explanation.isEmpty()) it.explanation = "spouse_fardan_wa_raddan"
                    else it.explanation += "|spouse_fardan_wa_raddan"
                }
                parts[spouses.first().person] = 1L
                return CalculationStep(StepType.RADD, 1L, parts)
            }

            val remaining = totalSpouseShare.denominator - totalSpouseShare.numerator
            
            val commonOthers = groupedOthers.values.fold(1L) { acc, group -> Fraction.lcm(acc, group.first().share.denominator) }
            val othersMasalahSum = groupedOthers.values.sumOf { it.first().share.numerator * (commonOthers / it.first().share.denominator) }
            
            val multiplier = if (othersMasalahSum == 0L) remaining else Fraction.lcm(remaining, othersMasalahSum)
            val finalBase = totalSpouseShare.denominator * (multiplier / remaining)
            
            val parts = mutableMapOf<Person, Long>()
            val pAzawjiyah = mutableMapOf<Person, Long>()
            val pArradiyah = mutableMapOf<Person, Long>()
            
            val spouseTotalPart = totalSpouseShare.numerator * (finalBase / totalSpouseShare.denominator)
            groupedSpouses.forEach { (_, group) ->
                val groupPart = group.first().share.numerator * (finalBase / group.first().share.denominator)
                val middleIndex = group.size / 2
                group.forEachIndexed { index, s ->
                    parts[s.person] = if (index == middleIndex) groupPart else 0L
                    pAzawjiyah[s.person] = if (index == middleIndex) totalSpouseShare.numerator else 0L
                }
            }
            if (othersMasalahSum > 0) {
                groupedOthers.forEach { (_, group) ->
                    val h = group.first()
                    val groupPart = (h.share.numerator * (commonOthers / h.share.denominator)) * (multiplier / othersMasalahSum)
                    val middleIndex = group.size / 2
                    group.forEachIndexed { index, it ->
                        parts[it.person] = if (index == middleIndex) groupPart else 0L
                        pArradiyah[it.person] = if (index == middleIndex) h.share.numerator * (commonOthers / h.share.denominator) else 0L
                    }
                }
            }
            
            val step = CalculationStep(StepType.RADD, finalBase, parts)
            step.baseAzawjiyah = totalSpouseShare.denominator
            step.baseArradiyah = othersMasalahSum
            step.baseArradiyahOriginal = commonOthers
            step.partsAzawjiyah = pAzawjiyah
            step.partsArradiyah = pArradiyah
            return step
        }
    }

    private fun getGroupKey(h: Heir, isMushtarakah: Boolean): String {
        if (isMushtarakah && (h.role == HeirRole.FULL_BROTHER || h.role == HeirRole.FULL_SISTER)) return "uterine_siblings"
        return when (h.role) {
            HeirRole.SON, HeirRole.DAUGHTER -> "descendants"
            HeirRole.FULL_BROTHER, HeirRole.FULL_SISTER -> "full_siblings"
            HeirRole.CONSANGUINE_BROTHER, HeirRole.CONSANGUINE_SISTER -> "cons_siblings"
            HeirRole.UTERINE_BROTHER, HeirRole.UTERINE_SISTER -> "uterine_siblings"
            HeirRole.SON_DESCENDANT -> "son_descendants_${h.distance}"
            else -> h.role.name
        }
    }

    private fun assignGroups(heirs: List<Heir>, isMushtarakah: Boolean) {
        var gid = 0
        
        heirs.filter { !it.isMahjub && (it.share.numerator > 0 || it.isAsabah) }
            .groupBy { getGroupKey(it, isMushtarakah) }
            .forEach { (_, group) ->
                if (group.size > 1) {
                    group.forEach { it.groupId = gid }
                    gid++
                }
            }
    }

    private fun getGroupWeight(group: List<Heir>, groupKey: String): Long {
        if (groupKey == "uterine_siblings") return group.size.toLong()
        val hasMale = group.any { it.gender == "M" }
        val hasFemale = group.any { it.gender == "F" }
        return if (hasMale && hasFemale) {
            group.sumOf { if (it.gender == "M") 2L else 1L }
        } else {
            group.size.toLong()
        }
    }

    private fun isMushtarakah(heirs: List<Heir>, hasChildren: Boolean): Boolean {
        if (!Global.settings.inheritanceHimariyya) return false
        val husband = heirs.find { it.role == HeirRole.HUSBAND && !it.isMahjub } ?: return false
        val motherOrGrandmother = heirs.find { (it.role == HeirRole.MOTHER || it.role == HeirRole.GRANDMOTHER) && !it.isMahjub } ?: return false
        val uterineSiblings = heirs.filter { (it.role == HeirRole.UTERINE_BROTHER || it.role == HeirRole.UTERINE_SISTER) && !it.isMahjub }
        if (uterineSiblings.size < 2) return false
        val fullBrothers = heirs.filter { it.role == HeirRole.FULL_BROTHER && !it.isMahjub }
        if (fullBrothers.isEmpty()) return false
        val father = heirs.find { it.role == HeirRole.FATHER && !it.isMahjub }
        val paternalGrandfather = heirs.find { it.role == HeirRole.PATERNAL_GRANDFATHER && !it.isMahjub }

        return !hasChildren && father == null && paternalGrandfather == null
    }

    private fun getSpouseFamiliesRobust(p: Person): List<Family> = gedcom.families.filter { fam -> fam.husbandRefs.any { it.ref == p.id } || fam.wifeRefs.any { it.ref == p.id } }
    private fun getParentFamiliesRobust(p: Person): List<Family> = gedcom.families.filter { fam -> fam.childRefs.any { it.ref == p.id } }
    private fun getFamilyHusbands(f: Family): List<Person> = f.husbandRefs.mapNotNull { r -> gedcom.getPerson(r.ref) }
    private fun getFamilyWives(f: Family): List<Person> = f.wifeRefs.mapNotNull { r -> gedcom.getPerson(r.ref) }
    private fun getFamilyChildren(f: Family): List<Person> = f.childRefs.mapNotNull { r -> gedcom.getPerson(r.ref) }
    private fun getFamilySpouses(f: Family): List<Person> = (f.husbandRefs + f.wifeRefs).mapNotNull { r -> gedcom.getPerson(r.ref) }
    private fun getPersonSex(p: Person): String = p.eventsFacts.find { it.tag == "SEX" }?.value ?: "M"

    private fun isMuslim(p: Person): Boolean {
        val rel = p.eventsFacts.find { it.tag == "RELI" }?.value
        return rel == null || rel.equals("Islam", ignoreCase = true)
    }

    private fun isNonBlood(child: Person, family: Family): Boolean {
        val type = child.parentFamilyRefs.find { it.ref == family.id }?.relationshipType
        return type == "adopted" || type == "foster" || type == "milk"
    }

    private fun getNonBloodType(child: Person, family: Family): String? {
        return child.parentFamilyRefs.find { it.ref == family.id }?.relationshipType
    }

    private fun isSlave(p: Person): Boolean {
        val freedom = p.eventsFacts.find { it.tag == "_FREE" }?.value
        return freedom != null && (freedom.equals("slave", ignoreCase = true)
                || freedom.equals("raqeeq", ignoreCase = true)
                || freedom.equals("amat", ignoreCase = true)
                || freedom.equals("oum al-walad", ignoreCase = true)
                || freedom.equals("oum_al_walad", ignoreCase = true))
    }

    private fun getEventDate(p: Person, tag: String): LocalDate? {
        val event = p.eventsFacts.find { it.tag == tag } ?: return null
        val dateStr = event.date ?: return null
        return DateConverter(dateStr).firstDate.date
    }

    private fun getEventDate(f: Family, tag: String): LocalDate? {
        val event = f.eventsFacts.find { it.tag == tag } ?: return null
        val dateStr = event.date ?: return null
        return DateConverter(dateStr).firstDate.date
    }

    private fun getDeathDate(p: Person): LocalDate? = getEventDate(p, "DEAT") ?: getEventDate(p, "BURI")
    private fun getBirthDate(p: Person): LocalDate? = getEventDate(p, "BIRT") ?: getEventDate(p, "CHR")

    private fun wasAliveAt(p: Person, referenceDate: LocalDate?): Boolean {
        if (referenceDate == null) return !U.isDead(p)
        val birth = getBirthDate(p)
        if (birth != null && birth.isAfter(referenceDate)) return false
        val death = getDeathDate(p)
        if (death != null && death.isBefore(referenceDate)) return false
        return true
    }

    private fun isZina(child: Person, family: Family): Boolean {
        if (!U.areMarried(family)) return true
        
        val birth = getBirthDate(child) ?: return false
        
        val marriage = getEventDate(family, "MARR")
        if (marriage != null && birth.isBefore(marriage)) return true
        
        val divorce = getEventDate(family, "DIV")
        if (divorce != null && birth.isAfter(divorce.plusMonths(9))) return true // 9 months buffer for Iddah
        
        return false
    }
}
