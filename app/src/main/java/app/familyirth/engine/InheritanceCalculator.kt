package app.familyirth.engine

import app.familygem.Global
import app.familygem.U
import app.familygem.constant.Status
import org.folg.gedcom.model.Family
import org.folg.gedcom.model.Gedcom
import org.folg.gedcom.model.Person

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
        var isAdopted: Boolean = false,
    )

    class Fraction(val numerator: Long, val denominator: Long) {
        fun add(other: Fraction): Fraction {
            val common = lcm(denominator, other.denominator)
            if (common == 0L) return this
            val res = Fraction((numerator * (common / denominator)) + (other.numerator * (common / other.denominator)), common)
            return res.simplify()
        }

        fun simplify(): Fraction {
            if (numerator == 0L) return Fraction(0, 1)
            val common = gcd(kotlin.math.abs(numerator), kotlin.math.abs(denominator))
            return Fraction(numerator / common, denominator / common)
        }

        override fun toString(): String = "$numerator/$denominator"

        companion object {
            fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
            fun lcm(a: Long, b: Long): Long {
                if (a == 0L || b == 0L) return 0L
                return kotlin.math.abs(a * b) / gcd(a, b)
            }
        }
    }

    enum class StepType { ASL, RADD, TASHIH }

    class CalculationStep(
        val type: StepType,
        val base: Long,
        val heirParts: Map<Person, Long>,
        val originalBase: Long = 0,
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
        var isAdopted: Boolean = false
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
            if (h.isAdopted) {
                h.isMahjub = true
                h.explanation = "excluded_by_adoption"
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

                val prioritizedGroups = sharerGroups.map { (key, heirs) ->
                    val h = heirs.first()
                    val priority = when {
                        h.role == HeirRole.HUSBAND || h.role == HeirRole.WIFE -> 1
                        h.role == HeirRole.MOTHER || h.role == HeirRole.FATHER || h.role == HeirRole.GRANDMOTHER || h.role == HeirRole.PATERNAL_GRANDFATHER -> 2
                        h.role == HeirRole.DAUGHTER -> 3
                        h.role == HeirRole.SON_DESCENDANT -> 4
                        h.role == HeirRole.FULL_SISTER -> 5 // User requested Full Sisters priority over Uterines
                        h.role == HeirRole.CONSANGUINE_SISTER -> 6
                        key == "uterine_siblings" -> 7
                        else -> 8
                    }
                    Triple(key, priority, heirs)
                }.groupBy { it.second }.toSortedMap()

                class GroupPart(var num: Long, var den: Long = 1)
                val finalGroupParts = mutableMapOf<String, GroupPart>()
                var remaining = originalAsl

                for ((level, groups) in prioritizedGroups) {
                    val levelRequired = groups.sumOf { it.third.first().share.numerator * (originalAsl / it.third.first().share.denominator) }
                    if (remaining >= levelRequired) {
                        groups.forEach { finalGroupParts[it.first] = GroupPart(it.third.first().share.numerator * (originalAsl / it.third.first().share.denominator)) }
                        remaining -= levelRequired
                    } else if (remaining > 0) {
                        groups.forEach { 
                            val pNum = it.third.first().share.numerator * (originalAsl / it.third.first().share.denominator) * remaining
                            val pDen = levelRequired
                            val common = Fraction.gcd(pNum, pDen)
                            finalGroupParts[it.first] = GroupPart(pNum / common, pDen / common) 
                        }
                        remaining = 0
                    } else {
                        groups.forEach { finalGroupParts[it.first] = GroupPart(0) }
                    }
                }

                var commonDen = 1L
                finalGroupParts.values.forEach { commonDen = Fraction.lcm(commonDen, it.den) }
                masalahBase = originalAsl * commonDen

                livingHeirs.forEach { h ->
                    val gPart = finalGroupParts[getGroupKey(h, isMushtarakah)]
                    if (gPart != null) {
                        val groupTotalPart = (gPart.num * (commonDen / gPart.den))
                        val group = sharerGroups[getGroupKey(h, isMushtarakah)]!!
                        val middleIndex = group.size / 2
                        partsOnOriginalAsl[h.person] = if (group.indexOf(h) == middleIndex) groupTotalPart else 0L
                    } else {
                        partsOnOriginalAsl[h.person] = 0L
                    }
                }
            } else {
                // Awl
                masalahBase = totalFixedPartsOnOriginalAsl
            }
        } else if (totalFixedPartsOnOriginalAsl < originalAsl && !hasAsabah) {
            // Radd
            raddStep = handleRadd(heirs, isMushtarakah)
            masalahBase = raddStep!!.base
            livingHeirs.forEach { h ->
                partsOnOriginalAsl[h.person] = raddStep!!.heirParts[h.person] ?: 0L
            }
        } else {
            // Normal or Residue
            masalahBase = originalAsl
            val residue = originalAsl - totalFixedPartsOnOriginalAsl
            if (residue > 0) {
                val priorityHeirs = findPriorityAsabahHeirs(heirs)
                if (priorityHeirs.isNotEmpty()) {
                    val first = priorityHeirs.first()
                    if (first.groupId != -1) {
                        baseGroupParts[first.groupId] = residue
                    } else {
                        partsOnOriginalAsl[first.person] = (partsOnOriginalAsl[first.person] ?: 0L) + residue
                    }
                }
            }
        }

        // Finalize baseGroupParts and baseIndividualParts (Column 3)
        val livingGroups = livingHeirs.groupBy { it.groupId }
        val groupPartsBeforeRadd = mutableMapOf<Int, Long>()
        livingGroups.forEach { (gid, group) ->
            if (gid != -1) {
                groupPartsBeforeRadd[gid] = group.sumOf { partsOnOriginalAslBeforeRadd[it.person] ?: 0L }
            }
        }

        livingGroups.forEach { (gid, group) ->
            if (gid == -1) {
                group.forEach { h ->
                    baseIndividualParts[h.person] = partsOnOriginalAsl[h.person] ?: 0L
                }
            } else {
                val fixedGroupTotalPart = group.sumOf { partsOnOriginalAsl[it.person] ?: 0L }
                val groupTotal = (baseGroupParts[gid] ?: 0L) + fixedGroupTotalPart
                baseGroupParts[gid] = groupTotal
                
                // Assign to middle person for Column 3 UI display
                val middleIndex = group.size / 2
                group.forEachIndexed { index, heir ->
                    baseIndividualParts[heir.person] = if (index == middleIndex) groupTotal else 0L
                }
            }
        }

        // 4. Tashih (Rectification)
        var globalMultiplier = 1L
        livingGroups.forEach { (gid, group) ->
            if (gid != -1) {
                val gPart = baseGroupParts[gid] ?: 0L
                if (gPart > 0) {
                    var heads = 0L
                    val groupKey = getGroupKey(group.first(), isMushtarakah)
                    val use2to1 = groupKey in listOf("descendants", "full_siblings", "cons_siblings") || groupKey.startsWith("son_descendants_")
                    group.forEach { h -> heads += if (use2to1 && h.gender == "M") 2 else 1 }
                    
                    val common = Fraction.gcd(gPart, heads)
                    val factor = heads / common
                    globalMultiplier = Fraction.lcm(globalMultiplier, factor)
                }
            }
        }

        val finalBase = masalahBase * globalMultiplier
        val individualFinalParts = mutableMapOf<Person, Long>()

        livingHeirs.forEach { h ->
            if (h.groupId == -1) {
                individualFinalParts[h.person] = (partsOnOriginalAsl[h.person] ?: 0L) * globalMultiplier
            } else {
                val gPart = baseGroupParts[h.groupId] ?: 0L
                val groupKey = getGroupKey(h, isMushtarakah)
                val use2to1 = groupKey in listOf("descendants", "full_siblings", "cons_siblings") || groupKey.startsWith("son_descendants_")
                
                var totalHeads = 0L
                livingGroups[h.groupId]?.forEach { totalHeads += if (use2to1 && it.gender == "M") 2 else 1 }
                if (totalHeads == 0L) totalHeads = 1L
                
                val myHeads = if (use2to1 && h.gender == "M") 2 else 1
                individualFinalParts[h.person] = (gPart * globalMultiplier * myHeads) / totalHeads
            }
        }

        val steps = mutableListOf<CalculationStep>()
        steps.add(CalculationStep(StepType.ASL, masalahBase, baseIndividualParts, originalBase = if (masalahBase != originalAsl) originalAsl else 0L))
        if (globalMultiplier > 1) {
            steps.add(CalculationStep(StepType.TASHIH, finalBase, individualFinalParts, originalBase = masalahBase))
        }

        val finalShares = heirs.map { h ->
            val pInAsl = baseIndividualParts[h.person] ?: 0L
            val pFinal = individualFinalParts[h.person] ?: 0L
            
            // Group share label for Column 2
            val groupHeirs = if (h.groupId == -1) listOf(h) else heirs.filter { it.groupId == h.groupId && !it.isMahjub }
            
            val groupLabel = if (h.explanation == "excluded_by_adoption") "gharib"
                             else if (h.isMahjub) "0"
                             else if (h.explanation == "umariyyah_case") "1/3 residue"
                             else if (h.explanation == "himariyya_case") "1/3 mushtarakah"
                             else if (h.explanation == "ibn_mubarak") "ibn_mubarak"
                             else if (h.explanation == "akh_mubarak") "akh_mubarak"
                             else if (h.isAsabah) {
                                 if (h.share.numerator > 0) {
                                     "${h.share.simplify()} + residue"
                                 }
                                 else "reste"
                             }
                             else if (h.share.numerator == 0L) "0" 
                             else {
                                 h.share.simplify().toString()
                             }

            val hs = HeirShare(
                h.person, h.role, 
                groupLabel,
                pInAsl,
                pFinal,
                finalBase,
                h.groupId,
                h.explanation
            ).apply { isAdopted = h.isAdopted }
            
            if (h.groupId == -1) {
                hs.partInAslBeforeRadd = partsOnOriginalAslBeforeRadd[h.person] ?: -1L
            } else {
                val groupHeirs = livingGroups[h.groupId] ?: emptyList()
                val middleIndex = groupHeirs.size / 2
                val isMiddle = groupHeirs.indexOf(h) == middleIndex
                hs.partInAslBeforeRadd = if (isMiddle) groupPartsBeforeRadd[h.groupId] ?: -1L else 0L
            }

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


    private fun divide(f: Fraction, count: Int): Fraction {
        if (count <= 1) return f
        return Fraction(f.numerator, f.denominator * count).simplify()
    }

    private fun identifyAllHeirs(deceased: Person, processedLiberators: Set<String> = emptySet()): List<Heir> {
        val heirs = mutableListOf<Heir>()
        val livingHeirIds = mutableSetOf<String>()
        val traversed = mutableSetOf<String>()
        traversed.add(deceased.id)

        fun addHeir(p: Person, role: HeirRole, distance: Int, isFull: Boolean = true, isPaternal: Boolean = true, isAdopted: Boolean = false): Heir? {
            if (p.id !in livingHeirIds && !U.isDead(p)) {
                val h = Heir(p, role, getPersonSex(p), distance, isFull = isFull, isPaternal = isPaternal, isAdopted = isAdopted)
                heirs.add(h)
                livingHeirIds.add(p.id)
                return h
            }
            return null
        }

        // 1. Spouses
        getSpouseFamiliesRobust(deceased).forEach { fam ->
            if (Status.getStatus(fam) == Status.MARRIED) {
                getFamilySpouses(fam).filter { it.id != deceased.id }.forEach {
                    addHeir(it, if (getPersonSex(it) == "F") HeirRole.WIFE else HeirRole.HUSBAND, 0)
                }
            }
        }

        // 2. Descendants (wa in nazal)
        fun collectDescendants(parent: Person, distance: Int, isAdoptedPath: Boolean = false) {
            val isParentMale = getPersonSex(parent) == "M"
            getSpouseFamiliesRobust(parent).forEach { fam ->
                if (!isParentMale || U.areMarried(fam)) { // Children from zina only inherit from mother
                    getFamilyChildren(fam).forEach { child ->
                        if (child.id !in traversed) {
                            traversed.add(child.id)
                            val currentlyAdopted = isAdoptedPath || isAdopted(child, fam)
                            val isMale = getPersonSex(child) == "M"
                            val role = if (distance == 1) (if (isMale) HeirRole.SON else HeirRole.DAUGHTER) else HeirRole.SON_DESCENDANT
                            addHeir(child, role, distance, isAdopted = currentlyAdopted)
                            if (isMale && (U.isDead(child) || !isMuslim(child) || isSlave(child))) {
                                collectDescendants(child, distance + 1, currentlyAdopted)
                            }
                        }
                    }
                }
            }
        }
        collectDescendants(deceased, 1)

        val hasMaleDescendant = heirs.any { (it.role == HeirRole.SON || (it.role == HeirRole.SON_DESCENDANT && it.gender == "M")) && isMuslim(it.person) && !isSlave(it.person) && !it.isAdopted }

        // 3. Ascendants (wa in 'ala)
        val parentFamilies = getParentFamiliesRobust(deceased)
        val fathers = mutableListOf<Pair<Person, Boolean>>()
        val mothers = mutableListOf<Pair<Person, Boolean>>()
        parentFamilies.forEach { fam ->
            val adopted = isAdopted(deceased, fam)
            getFamilyHusbands(fam).forEach { fathers.add(it to adopted) }
            getFamilyWives(fam).forEach { mothers.add(it to adopted) }
        }

        fathers.distinctBy { it.first.id }.forEach { (f, adopted) -> addHeir(f, HeirRole.FATHER, 1, isAdopted = adopted) }
        mothers.distinctBy { it.first.id }.forEach { (m, adopted) -> addHeir(m, HeirRole.MOTHER, 1, isAdopted = adopted) }

        fun collectPaternalAncestors(current: Person, distance: Int, isAdoptedPath: Boolean) {
            getParentFamiliesRobust(current).filter { U.areMarried(it) }.forEach { fam ->
                val currentlyAdopted = isAdoptedPath || isAdopted(current, fam)
                getFamilyHusbands(fam).forEach { f ->
                    if (f.id !in traversed) {
                        traversed.add(f.id)
                        addHeir(f, HeirRole.PATERNAL_GRANDFATHER, distance, isAdopted = currentlyAdopted)
                        collectPaternalAncestors(f, distance + 1, currentlyAdopted)
                    }
                }
            }
        }
        fathers.forEach { (f, adopted) -> collectPaternalAncestors(f, 1, adopted) }

        fun collectGrandmothers(current: Person, distance: Int, maternal: Boolean, isAdoptedPath: Boolean) {
            getParentFamiliesRobust(current).forEach { fam ->
                val isMarried = U.areMarried(fam)
                val currentlyAdopted = isAdoptedPath || isAdopted(current, fam)
                getFamilyWives(fam).forEach { m ->
                    if (m.id !in traversed) {
                        if (maternal || isMarried) {
                            traversed.add(m.id)
                            addHeir(m, HeirRole.GRANDMOTHER, distance, isPaternal = !maternal, isAdopted = currentlyAdopted)
                            collectGrandmothers(m, distance + 1, maternal, currentlyAdopted)
                        }
                    }
                }
                getFamilyHusbands(fam).forEach { f ->
                    if (f.id !in traversed) {
                        if (!maternal && isMarried) {
                            traversed.add(f.id)
                            collectGrandmothers(f, distance + 1, maternal, currentlyAdopted)
                        }
                    }
                }
            }
        }
        mothers.forEach { (m, adopted) -> collectGrandmothers(m, distance = 1, maternal = true, isAdoptedPath = adopted) }
        fathers.forEach { (f, adopted) -> collectGrandmothers(f, distance = 1, maternal = false, isAdoptedPath = adopted) }

        // 4. Collaterals
        val siblings = mutableSetOf<Triple<Person, Boolean, Boolean>>() // Person, isAdoptedFromFather, isAdoptedFromMother
        fathers.forEach { (p, adopted) ->
            val isFather = getPersonSex(p) == "M"
            getSpouseFamiliesRobust(p).forEach { fam ->
                if (!isFather || U.areMarried(fam)) {
                    getFamilyChildren(fam).filter { it.id != deceased.id }.forEach { child ->
                        val existing = siblings.find { it.first.id == child.id }
                        if (existing != null) {
                            siblings.remove(existing)
                            siblings.add(Triple(child, existing.second || adopted, existing.third))
                        } else {
                            siblings.add(Triple(child, adopted, false))
                        }
                    }
                }
            }
        }
        mothers.forEach { (p, adopted) ->
            getSpouseFamiliesRobust(p).forEach { fam ->
                getFamilyChildren(fam).filter { it.id != deceased.id }.forEach { child ->
                    val existing = siblings.find { it.first.id == child.id }
                    if (existing != null) {
                        siblings.remove(existing)
                        siblings.add(Triple(child, existing.second, existing.third || adopted))
                    } else {
                        siblings.add(Triple(child, false, adopted))
                    }
                }
            }
        }

        siblings.filter { !U.isDead(it.first) }.forEach { (s, adoptedF, adoptedM) ->
            val sParentFams = getParentFamiliesRobust(s)
            val sFathers = sParentFams.filter { U.areMarried(it) }.flatMap { getFamilyHusbands(it) }
            val sMothers = sParentFams.flatMap { getFamilyWives(it) }
            
            val isFullSib = fathers.any { it.first in sFathers } && mothers.any { it.first in sMothers }
            val isConsSib = fathers.any { it.first in sFathers } && mothers.none { it.first in sMothers }
            val isUterineSib = mothers.any { it.first in sMothers } && (fathers.isEmpty() || fathers.none { it.first in sFathers })

            // A sibling relation is blood ONLY if it shares a blood parent
            // Full sibling needs blood from BOTH parents
            // Consanguine sibling needs blood from father
            // Uterine sibling needs blood from mother
            
            val isAdoptedRelation = when {
                isFullSib -> adoptedF || adoptedM || sParentFams.any { fam -> 
                    val fAdopted = getFamilyHusbands(fam).any { it.id in fathers.map { it.first.id } } && isAdopted(s, fam)
                    val mAdopted = getFamilyWives(fam).any { it.id in mothers.map { it.first.id } } && isAdopted(s, fam)
                    fAdopted || mAdopted
                }
                isConsSib -> adoptedF || sParentFams.any { fam -> getFamilyHusbands(fam).any { it.id in fathers.map { it.first.id } } && isAdopted(s, fam) }
                isUterineSib -> adoptedM || sParentFams.any { fam -> getFamilyWives(fam).any { it.id in mothers.map { it.first.id } } && isAdopted(s, fam) }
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
                addHeir(s, it, 1, isFull = (it == HeirRole.FULL_BROTHER || it == HeirRole.FULL_SISTER), isAdopted = isAdoptedRelation)
            }
        }

        siblings.forEach { (s, adoptedF, adoptedM) ->
            if (s.id !in traversed) {
                traversed.add(s.id)
                val sParentFams = getParentFamiliesRobust(s)
                val sFathers = sParentFams.filter { U.areMarried(it) }.flatMap { getFamilyHusbands(it) }
                val sMothers = sParentFams.flatMap { getFamilyWives(it) }
                
                val isFull = fathers.any { it.first in sFathers } && mothers.any { it.first in sMothers }
                val isCons = fathers.any { it.first in sFathers } && mothers.none { it.first in sMothers }
                
                if (isFull || isCons) {
                    val isAdoptedRelation = if (isFull) (adoptedF || adoptedM) else adoptedF
                    fun collectBroDesc(parent: Person, dist: Int, isAdoptedPath: Boolean) {
                        val isParMale = getPersonSex(parent) == "M"
                        getSpouseFamiliesRobust(parent).forEach { fam ->
                            if (!isParMale || U.areMarried(fam)) {
                                getFamilyChildren(fam).forEach { child ->
                                    if (child.id !in traversed) {
                                        traversed.add(child.id)
                                        val currentlyAdopted = isAdoptedPath || isAdopted(child, fam)
                                        if (getPersonSex(child) == "M") {
                                            addHeir(child, HeirRole.BROTHER_DESCENDANT, dist, isFull = isFull, isAdopted = currentlyAdopted)
                                            if (U.isDead(child) || !isMuslim(child) || isSlave(child)) collectBroDesc(child, dist + 1, currentlyAdopted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    collectBroDesc(s, 2, isAdoptedRelation)
                }
            }
        }

        val unclesAncestorsTraversed = mutableSetOf<String>()
        fun collectUnclesRecursive(ancestor: Person, distance: Int, isAdoptedPath: Boolean) {
            if (ancestor.id in unclesAncestorsTraversed) return
            unclesAncestorsTraversed.add(ancestor.id)

            val parentFams = getParentFamiliesRobust(ancestor)
            val afs = mutableListOf<Pair<Person, Boolean>>()
            val ams = mutableListOf<Pair<Person, Boolean>>()
            parentFams.forEach { fam ->
                val adopted = isAdoptedPath || isAdopted(ancestor, fam)
                getFamilyHusbands(fam).filter { U.areMarried(fam) }.forEach { afs.add(it to adopted) }
                getFamilyWives(fam).forEach { ams.add(it to adopted) }
            }
            
            (afs + ams).forEach { (p, pAdopted) ->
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
                                        val uAdopted = pAdopted || isAdopted(u, fam)
                                        addHeir(u, HeirRole.PATERNAL_UNCLE, distance, isFull = isFull, isAdopted = uAdopted)
                                        if (U.isDead(u) || !isMuslim(u) || isSlave(u)) {
                                            fun collectUncleDesc(par: Person, d: Int, isAdPath: Boolean) {
                                                val isPmale = getPersonSex(par) == "M"
                                                getSpouseFamiliesRobust(par).forEach { f2 ->
                                                    if (!isPmale || U.areMarried(f2)) {
                                                        getFamilyChildren(f2).forEach { child ->
                                                            if (child.id !in traversed) {
                                                                traversed.add(child.id)
                                                                val curAdopted = isAdPath || isAdopted(child, f2)
                                                                if (getPersonSex(child) == "M") {
                                                                    addHeir(child, HeirRole.PATERNAL_UNCLE_DESCENDANT, d, isFull = isFull, isAdopted = curAdopted)
                                                                    if (U.isDead(child) || !isMuslim(child) || isSlave(child)) collectUncleDesc(child, d + 1, curAdopted)
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            collectUncleDesc(u, distance + 1, uAdopted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            afs.forEach { (af, adopted) -> collectUnclesRecursive(af, distance + 1, adopted) }
        }
        fathers.forEach { (f, adopted) -> collectUnclesRecursive(f, 2, adopted) }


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
        val aliveAsabah = heirs.filter { !it.isMahjub && it.isAsabah && (it.gender == "M" || it.role == HeirRole.LIBERATOR) }
        if (aliveAsabah.isEmpty()) return emptyList()

        val priorityGroups = listOf(
            HeirRole.SON, HeirRole.SON_DESCENDANT,
            HeirRole.FATHER, HeirRole.PATERNAL_GRANDFATHER,
            HeirRole.FULL_BROTHER, HeirRole.CONSANGUINE_BROTHER,
            HeirRole.BROTHER_DESCENDANT, HeirRole.PATERNAL_UNCLE, HeirRole.PATERNAL_UNCLE_DESCENDANT,
            HeirRole.LIBERATOR
        )

        val sonDescendants = aliveAsabah.filter { it.role == HeirRole.SON_DESCENDANT }
        val minSonDist = sonDescendants.minOfOrNull { it.distance }
        val broDescendants = aliveAsabah.filter { it.role == HeirRole.BROTHER_DESCENDANT }
        val minBroDist = broDescendants.minOfOrNull { it.distance }
        val uncles = aliveAsabah.filter { it.role == HeirRole.PATERNAL_UNCLE }
        val minUncleDist = uncles.minOfOrNull { it.distance }
        val cousinDescendants = aliveAsabah.filter { it.role == HeirRole.PATERNAL_UNCLE_DESCENDANT }
        val minCousinDist = cousinDescendants.minOfOrNull { it.distance }

        for (role in priorityGroups) {
            val group = aliveAsabah.filter { h ->
                when (role) {
                    HeirRole.SON -> h.role == HeirRole.SON
                    HeirRole.SON_DESCENDANT -> h.role == HeirRole.SON_DESCENDANT && h.distance == minSonDist
                    HeirRole.FATHER -> h.role == HeirRole.FATHER
                    HeirRole.PATERNAL_GRANDFATHER -> h.role == HeirRole.PATERNAL_GRANDFATHER && h.distance == (aliveAsabah.filter { it.role == HeirRole.PATERNAL_GRANDFATHER }.minOfOrNull { it.distance } ?: 0)
                    HeirRole.FULL_BROTHER -> h.role == HeirRole.FULL_BROTHER
                    HeirRole.CONSANGUINE_BROTHER -> h.role == HeirRole.CONSANGUINE_BROTHER
                    HeirRole.BROTHER_DESCENDANT -> h.role == HeirRole.BROTHER_DESCENDANT && h.distance == minBroDist && h.isFull == (broDescendants.filter { it.distance == minBroDist }.any { it.isFull } && h.isFull)
                    HeirRole.PATERNAL_UNCLE -> h.role == HeirRole.PATERNAL_UNCLE && h.distance == minUncleDist && h.isFull == (uncles.filter { it.distance == minUncleDist }.any { it.isFull } && h.isFull)
                    HeirRole.PATERNAL_UNCLE_DESCENDANT -> h.role == HeirRole.PATERNAL_UNCLE_DESCENDANT && h.distance == minCousinDist && h.isFull == (cousinDescendants.filter { it.distance == minCousinDist }.any { it.isFull } && h.isFull)
                    HeirRole.LIBERATOR -> h.role == HeirRole.LIBERATOR
                    else -> false
                }
            }
            if (group.isNotEmpty()) return group
        }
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
                    if (hasMaleDescendant || father != null) { h.isMahjub = true; h.explanation = "mahjub_by_male_descendant" }
                    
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
                    if (hasMaleDescendant || father != null || heirs.any { it.role == HeirRole.PATERNAL_GRANDFATHER && !it.isMahjub } || fb != null || heirs.any { it.role == HeirRole.CONSANGUINE_BROTHER && !it.isMahjub }) {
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
        val aliveAsabah = heirs.filter { !it.isMahjub && it.isAsabah }
        if (aliveAsabah.isEmpty()) return emptyList()

        val priorityGroups = listOf(
            HeirRole.SON, HeirRole.DAUGHTER, HeirRole.SON_DESCENDANT,
            HeirRole.FATHER, HeirRole.PATERNAL_GRANDFATHER,
            HeirRole.FULL_BROTHER, HeirRole.FULL_SISTER,
            HeirRole.CONSANGUINE_BROTHER, HeirRole.CONSANGUINE_SISTER,
            HeirRole.BROTHER_DESCENDANT, HeirRole.PATERNAL_UNCLE, HeirRole.PATERNAL_UNCLE_DESCENDANT,
            HeirRole.LIBERATOR
        )

        val sonDescendants = aliveAsabah.filter { it.role == HeirRole.SON_DESCENDANT }
        val minSonDist = sonDescendants.minOfOrNull { it.distance }
        val broDescendants = aliveAsabah.filter { it.role == HeirRole.BROTHER_DESCENDANT }
        val minBroDist = broDescendants.minOfOrNull { it.distance }
        val uncles = aliveAsabah.filter { it.role == HeirRole.PATERNAL_UNCLE }
        val minUncleDist = uncles.minOfOrNull { it.distance }
        val cousinDescendants = aliveAsabah.filter { it.role == HeirRole.PATERNAL_UNCLE_DESCENDANT }
        val minCousinDist = cousinDescendants.minOfOrNull { it.distance }

        for (role in priorityGroups) {
            val group = aliveAsabah.filter { h ->
                when (role) {
                    HeirRole.SON -> h.role == HeirRole.SON
                    HeirRole.DAUGHTER -> h.role == HeirRole.DAUGHTER
                    HeirRole.SON_DESCENDANT -> h.role == HeirRole.SON_DESCENDANT && h.distance == minSonDist
                    HeirRole.FATHER -> h.role == HeirRole.FATHER
                    HeirRole.PATERNAL_GRANDFATHER -> h.role == HeirRole.PATERNAL_GRANDFATHER && h.distance == (aliveAsabah.filter { it.role == HeirRole.PATERNAL_GRANDFATHER }.minOfOrNull { it.distance } ?: 0)
                    HeirRole.FULL_BROTHER -> h.role == HeirRole.FULL_BROTHER
                    HeirRole.FULL_SISTER -> h.role == HeirRole.FULL_SISTER
                    HeirRole.CONSANGUINE_BROTHER -> h.role == HeirRole.CONSANGUINE_BROTHER
                    HeirRole.CONSANGUINE_SISTER -> h.role == HeirRole.CONSANGUINE_SISTER
                    HeirRole.BROTHER_DESCENDANT -> h.role == HeirRole.BROTHER_DESCENDANT && h.distance == minBroDist && h.isFull == (broDescendants.filter { it.distance == minBroDist }.any { it.isFull } && h.isFull)
                    HeirRole.PATERNAL_UNCLE -> h.role == HeirRole.PATERNAL_UNCLE && h.distance == minUncleDist && h.isFull == (uncles.filter { it.distance == minUncleDist }.any { it.isFull } && h.isFull)
                    HeirRole.PATERNAL_UNCLE_DESCENDANT -> h.role == HeirRole.PATERNAL_UNCLE_DESCENDANT && h.distance == minCousinDist && h.isFull == (cousinDescendants.filter { it.distance == minCousinDist }.any { it.isFull } && h.isFull)
                    HeirRole.LIBERATOR -> h.role == HeirRole.LIBERATOR
                    else -> false
                }
            }
            if (group.isNotEmpty()) {
                if (role == HeirRole.SON || role == HeirRole.DAUGHTER) return aliveAsabah.filter { it.role == HeirRole.SON || it.role == HeirRole.DAUGHTER }
                if (role == HeirRole.SON_DESCENDANT) return aliveAsabah.filter { it.role == HeirRole.SON_DESCENDANT && it.distance == minSonDist }
                if (role == HeirRole.FULL_BROTHER || role == HeirRole.FULL_SISTER) return aliveAsabah.filter { it.role == HeirRole.FULL_BROTHER || it.role == HeirRole.FULL_SISTER }
                if (role == HeirRole.CONSANGUINE_BROTHER || role == HeirRole.CONSANGUINE_SISTER) return aliveAsabah.filter { it.role == HeirRole.CONSANGUINE_BROTHER || it.role == HeirRole.CONSANGUINE_SISTER }
                if (role == HeirRole.LIBERATOR) return aliveAsabah.filter { it.role == HeirRole.LIBERATOR }
                return group
            }
        }
        return emptyList()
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

    private fun isAdopted(child: Person, family: Family): Boolean {
        return child.parentFamilyRefs.find { it.ref == family.id }?.relationshipType == "adopted"
    }

    private fun isSlave(p: Person): Boolean {
        val freedom = p.eventsFacts.find { it.tag == "_FREE" }?.value
        return freedom != null && (freedom.equals("slave", ignoreCase = true)
                || freedom.equals("raqeeq", ignoreCase = true)
                || freedom.equals("amat", ignoreCase = true)
                || freedom.equals("oum al-walad", ignoreCase = true)
                || freedom.equals("oum_al_walad", ignoreCase = true))
    }
}
