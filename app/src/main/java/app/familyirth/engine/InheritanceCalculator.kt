package app.familyirth.engine

import app.familygem.Global
import app.familygem.U
import org.folg.gedcom.model.Family
import org.folg.gedcom.model.Gedcom
import org.folg.gedcom.model.Person

class InheritanceCalculator(val gedcom: Gedcom) {

    enum class HeirRole {
        HUSBAND, WIFE, FATHER, MOTHER, SON, DAUGHTER, SON_DESCENDANT,
        PATERNAL_GRANDFATHER, GRANDMOTHER,
        FULL_BROTHER, FULL_SISTER, CONSANGUINE_BROTHER, CONSANGUINE_SISTER, UTERINE_BROTHER, UTERINE_SISTER,
        BROTHER_DESCENDANT, PATERNAL_UNCLE, PATERNAL_UNCLE_DESCENDANT, DISTANT_RELATIVE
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
        val originalBase: Long = 0
    )

    class CalculationResult(
        val heirs: List<HeirShare>,
        val steps: List<CalculationStep>
    )

    class HeirShare(
        val person: Person,
        val role: HeirRole,
        val label: String,
        val partInAsl: Long,
        val finalPart: Long,
        val finalBase: Long,
        val groupId: Int,
        val explanation: String
    )

    fun calculate(deceased: Person): CalculationResult {
        val heirs = identifyAllHeirs(deceased)
        val hasChildren = heirs.any { (it.role == HeirRole.SON || it.role == HeirRole.DAUGHTER || it.role == HeirRole.SON_DESCENDANT) && !it.isMahjub }
        val isMushtarakah = isMushtarakah(heirs, hasChildren)

        // 1. Apply Blocking Rules
        applyExclusionRules(heirs, hasChildren)

        // 2. Initial Fixed Shares (GROUP level shares)
        assignFixedShares(heirs, hasChildren, isMushtarakah)
        assignGroups(heirs, isMushtarakah)

        val livingHeirs = heirs.filter { !it.isMahjub }

        // Initial Asl (LCD of all denominators of fixed shares)
        var originalAsl = 1L
        livingHeirs.filter { it.share.numerator > 0 }.forEach {
            originalAsl = Fraction.lcm(originalAsl, it.share.denominator)
        }
        if (originalAsl == 0L) originalAsl = 1L

        // Calculate parts based on originalAsl
        var totalFixedPartsOnOriginalAsl = 0L
        val partsOnOriginalAsl = mutableMapOf<Person, Long>() // individual or group-representative parts
        val accountedGroups = mutableSetOf<Int>()
        
        livingHeirs.forEach { h ->
            if (h.share.numerator > 0) {
                val p = h.share.numerator * (originalAsl / h.share.denominator)
                partsOnOriginalAsl[h.person] = p
                if (h.groupId == -1 || h.groupId !in accountedGroups) {
                    totalFixedPartsOnOriginalAsl += p
                    if (h.groupId != -1) accountedGroups.add(h.groupId)
                }
            } else {
                partsOnOriginalAsl[h.person] = 0L
            }
        }

        var masalahBase: Long
        val baseGroupParts = mutableMapOf<Int, Long>()
        val baseIndividualParts = mutableMapOf<Person, Long>() // For Column 3 display
        val hasAsabah = livingHeirs.any { it.isAsabah }

        if (totalFixedPartsOnOriginalAsl > originalAsl) {
            if (Global.settings.inheritanceAwl == "ibn_abbas") {
                // Ibn Abbas view: Prioritized heirs take their full share, others take the remainder.
                val prioritizedHeirs = livingHeirs.filter { isPrioritized(it.role) }
                val delayedHeirs = livingHeirs.filter { !isPrioritized(it.role) }

                var totalPrioritizedParts = 0L
                val accountedGroupsP = mutableSetOf<Int>()
                prioritizedHeirs.forEach { h ->
                    if (h.share.numerator > 0) {
                        val p = h.share.numerator * (originalAsl / h.share.denominator)
                        if (h.groupId == -1 || h.groupId !in accountedGroupsP) {
                            totalPrioritizedParts += p
                            if (h.groupId != -1) accountedGroupsP.add(h.groupId)
                        }
                    }
                }

                val remainderForDelayed = kotlin.math.max(0L, originalAsl - totalPrioritizedParts)

                var totalDelayedOriginalParts = 0L
                val accountedGroupsD = mutableSetOf<Int>()
                delayedHeirs.forEach { h ->
                    if (h.share.numerator > 0) {
                        val p = h.share.numerator * (originalAsl / h.share.denominator)
                        if (h.groupId == -1 || h.groupId !in accountedGroupsD) {
                            totalDelayedOriginalParts += p
                            if (h.groupId != -1) accountedGroupsD.add(h.groupId)
                        }
                    }
                }

                if (totalDelayedOriginalParts > 0) {
                    masalahBase = originalAsl * totalDelayedOriginalParts
                    prioritizedHeirs.forEach { h ->
                        partsOnOriginalAsl[h.person] = (h.share.numerator * (originalAsl / h.share.denominator)) * totalDelayedOriginalParts
                    }
                    delayedHeirs.forEach { h ->
                        val originalPart = h.share.numerator * (originalAsl / h.share.denominator)
                        partsOnOriginalAsl[h.person] = originalPart * remainderForDelayed
                    }
                } else {
                    masalahBase = originalAsl
                }
            } else {
                // Awl
                masalahBase = totalFixedPartsOnOriginalAsl
            }
        } else if (totalFixedPartsOnOriginalAsl < originalAsl && !hasAsabah) {
            // Radd
            val raddResult = handleRadd(heirs)
            masalahBase = raddResult.base
            livingHeirs.forEach { h ->
                partsOnOriginalAsl[h.person] = raddResult.heirParts[h.person] ?: 0L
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
        livingGroups.forEach { (gid, group) ->
            if (gid == -1) {
                group.forEach { h ->
                    baseIndividualParts[h.person] = partsOnOriginalAsl[h.person] ?: 0L
                }
            } else {
                // The fixed share is the same for all members of the group
                val fixedGroupPart = partsOnOriginalAsl[group.first().person] ?: 0L
                val groupTotal = (baseGroupParts[gid] ?: 0L) + fixedGroupPart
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
                    val groupKey = getGroupKey(group.first())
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
                val groupKey = getGroupKey(h)
                val use2to1 = groupKey in listOf("descendants", "full_siblings", "cons_siblings") || groupKey.startsWith("son_descendants_")
                
                var totalHeads = 0L
                livingGroups[h.groupId]?.forEach { totalHeads += if (use2to1 && it.gender == "M") 2 else 1 }
                if (totalHeads == 0L) totalHeads = 1L
                
                val myHeads = if (use2to1 && h.gender == "M") 2 else 1
                individualFinalParts[h.person] = (gPart * globalMultiplier * myHeads) / totalHeads
            }
        }

        val steps = mutableListOf<CalculationStep>()
        steps.add(CalculationStep(StepType.ASL, masalahBase, baseIndividualParts))
        if (globalMultiplier > 1) {
            steps.add(CalculationStep(StepType.TASHIH, finalBase, individualFinalParts, originalBase = masalahBase))
        }

        val finalShares = heirs.map { h ->
            val pInAsl = baseIndividualParts[h.person] ?: 0L
            val pFinal = individualFinalParts[h.person] ?: 0L
            
            // Group share label for Column 2
            val groupHeirs = if (h.groupId == -1) listOf(h) else heirs.filter { it.groupId == h.groupId && !it.isMahjub }
            val firstInGroup = groupHeirs.firstOrNull()
            
            val groupLabel = if (h.isMahjub) "0"
                             else if (h.explanation == "umariyyah_case") "1/3 residue"
                             else if (h.explanation == "himariyya_case") "1/3 mushtarakah"
                             else if (h.explanation == "spouse_fardan_wa_raddan") "Fardan wa raddan"
                             else if (h.explanation == "ibn_mubarak") "ibn_mubarak"
                             else if (h.explanation == "akh_mubarak") "akh_mubarak"
                             else if (h.isAsabah) {
                                 if (h.share.numerator > 0) "${h.share.simplify()} + residue"
                                 else "reste"
                             }
                             else if (h.share.numerator == 0L) "0" 
                             else firstInGroup?.share?.simplify()?.toString() ?: "0"

            HeirShare(
                h.person, h.role, 
                groupLabel,
                pInAsl,
                pFinal,
                finalBase,
                h.groupId,
                h.explanation
            )
        }

        return CalculationResult(finalShares, steps)
    }


    private fun identifyAllHeirs(deceased: Person): List<Heir> {
        val heirs = mutableListOf<Heir>()
        val livingHeirIds = mutableSetOf<String>()
        val traversed = mutableSetOf<String>()
        traversed.add(deceased.id)

        fun addHeir(p: Person, role: HeirRole, distance: Int, isFull: Boolean = true, isPaternal: Boolean = true): Heir? {
            if (p.id !in livingHeirIds && !U.isDead(p)) {
                val h = Heir(p, role, getPersonSex(p), distance, isFull = isFull, isPaternal = isPaternal)
                heirs.add(h)
                livingHeirIds.add(p.id)
                return h
            }
            return null
        }

        // 1. Spouses
        getSpouseFamiliesRobust(deceased).forEach { fam ->
            getFamilySpouses(fam).filter { it.id != deceased.id }.forEach { 
                addHeir(it, if (getPersonSex(it) == "F") HeirRole.WIFE else HeirRole.HUSBAND, 0)
            }
        }

        // 2. Descendants (wa in nazal)
        fun collectDescendants(parent: Person, distance: Int) {
            getSpouseFamiliesRobust(parent).forEach { fam ->
                getFamilyChildren(fam).forEach { child ->
                    if (child.id !in traversed) {
                        traversed.add(child.id)
                        val isMale = getPersonSex(child) == "M"
                        val role = if (distance == 1) (if (isMale) HeirRole.SON else HeirRole.DAUGHTER) else HeirRole.SON_DESCENDANT
                        addHeir(child, role, distance)
                        if (isMale && U.isDead(child)) {
                            collectDescendants(child, distance + 1)
                        }
                    }
                }
            }
        }
        collectDescendants(deceased, 1)

        val hasMaleDescendant = heirs.any { (it.role == HeirRole.SON || (it.role == HeirRole.SON_DESCENDANT && it.gender == "M")) }

        // 3. Ascendants (wa in 'ala)
        val parentFamilies = getParentFamiliesRobust(deceased)
        val fathers = parentFamilies.asSequence().flatMap { getFamilyHusbands(it) }.distinct().toList()
        val mothers = parentFamilies.asSequence().flatMap { getFamilyWives(it) }.distinct().toList()

        val livingFather = fathers.firstNotNullOfOrNull { addHeir(it, HeirRole.FATHER, 1) }
        val livingMother = mothers.firstNotNullOfOrNull { addHeir(it, HeirRole.MOTHER, 1) }

        fun collectPaternalAncestors(current: Person, distance: Int) {
            getParentFamiliesRobust(current).flatMap { getFamilyHusbands(it) }.forEach { f ->
                if (f.id !in traversed) {
                    traversed.add(f.id)
                    val h = addHeir(f, HeirRole.PATERNAL_GRANDFATHER, distance)
                    if (h == null && U.isDead(f)) {
                        collectPaternalAncestors(f, distance + 1)
                    }
                }
            }
        }
        if (livingFather == null) {
            fathers.forEach { collectPaternalAncestors(it, 1) }
        }

        fun collectGrandmothers(current: Person, distance: Int, maternal: Boolean) {
            getParentFamiliesRobust(current).forEach { fam ->
                getFamilyWives(fam).forEach { m ->
                    if (m.id !in traversed) {
                        traversed.add(m.id)
                        val h = addHeir(m, HeirRole.GRANDMOTHER, distance, isPaternal = !maternal)
                        if (h == null && U.isDead(m)) {
                            collectGrandmothers(m, distance + 1, maternal)
                        }
                    }
                }
                getFamilyHusbands(fam).forEach { f ->
                    if (f.id !in traversed) {
                        traversed.add(f.id)
                        if (!maternal && U.isDead(f)) {
                            collectGrandmothers(f, distance + 1, maternal)
                        }
                    }
                }
            }
        }
        if (livingMother == null) {
            mothers.forEach { collectGrandmothers(it, distance = 1, maternal = true) }
        }
        if (livingMother == null && livingFather == null) {
            fathers.forEach { collectGrandmothers(it, distance = 1, maternal = false) }
        }

        // 4. Collaterals
        if (livingFather == null && !hasMaleDescendant) {
            val siblings = mutableSetOf<Person>()
            (fathers + mothers).forEach { p ->
                getSpouseFamiliesRobust(p).forEach { fam ->
                    getFamilyChildren(fam).filter { it.id != deceased.id }.forEach { siblings.add(it) }
                }
            }

            siblings.filter { !U.isDead(it) }.forEach { s ->
                val sParents = getParentFamiliesRobust(s).flatMap { getFamilySpouses(it) }
                val isFullSib = fathers.any { it in sParents } && mothers.any { it in sParents }
                val isConsSib = fathers.any { it in sParents } && mothers.none { it in sParents }
                val isUterineSib = mothers.any { it in sParents } && fathers.none { it in sParents }

                val sSex = getPersonSex(s)
                val role = when {
                    isFullSib -> if (sSex == "F") HeirRole.FULL_SISTER else HeirRole.FULL_BROTHER
                    isConsSib -> if (sSex == "F") HeirRole.CONSANGUINE_SISTER else HeirRole.CONSANGUINE_BROTHER
                    isUterineSib -> if (sSex == "F") HeirRole.UTERINE_SISTER else HeirRole.UTERINE_BROTHER
                    else -> null
                }
                
                role?.let {
                    addHeir(s, it, 1, isFull = (it == HeirRole.FULL_BROTHER || it == HeirRole.FULL_SISTER))
                }
            }

            siblings.forEach { s ->
                if (U.isDead(s) && s.id !in traversed) {
                    traversed.add(s.id)
                    val sParents = getParentFamiliesRobust(s).flatMap { getFamilySpouses(it) }
                    val isFull = fathers.any { it in sParents } && mothers.any { it in sParents }
                    val isCons = fathers.any { it in sParents } && mothers.none { it in sParents }
                    if (isFull || isCons) {
                        fun collectBroDesc(parent: Person, dist: Int) {
                            getSpouseFamiliesRobust(parent).forEach { fam ->
                                getFamilyChildren(fam).forEach { child ->
                                    if (child.id !in traversed) {
                                        traversed.add(child.id)
                                        if (getPersonSex(child) == "M") {
                                            val h = addHeir(child, HeirRole.BROTHER_DESCENDANT, dist, isFull = isFull)
                                            if (h == null && U.isDead(child)) collectBroDesc(child, dist + 1)
                                        }
                                    }
                                }
                            }
                        }
                        collectBroDesc(s, 2)
                    }
                }
            }

            fun collectUnclesRecursive(ancestor: Person, distance: Int) {
                val parentFams = getParentFamiliesRobust(ancestor)
                val afs = parentFams.flatMap { getFamilyHusbands(it) }
                val ams = parentFams.flatMap { getFamilyWives(it) }
                
                (afs + ams).forEach { p ->
                    getSpouseFamiliesRobust(p).forEach { fam ->
                        getFamilyChildren(fam).filter { it.id != ancestor.id }.forEach { u ->
                            if (u.id !in traversed) {
                                traversed.add(u.id)
                                val isM = getPersonSex(u) == "M"
                                if (isM) {
                                    val uParents = getParentFamiliesRobust(u).flatMap { getFamilySpouses(it) }
                                    val isFull = afs.any { it in uParents } && ams.any { it in uParents }
                                    val isPaternal = afs.any { it in uParents }
                                    if (isPaternal) {
                                        val h = addHeir(u, HeirRole.PATERNAL_UNCLE, distance, isFull = isFull)
                                        if (h == null && U.isDead(u)) {
                                            fun collectUncleDesc(par: Person, d: Int) {
                                                getSpouseFamiliesRobust(par).forEach { f2 ->
                                                    getFamilyChildren(f2).forEach { child ->
                                                        if (child.id !in traversed) {
                                                            traversed.add(child.id)
                                                            if (getPersonSex(child) == "M") {
                                                                val hD = addHeir(child, HeirRole.PATERNAL_UNCLE_DESCENDANT, d, isFull = isFull)
                                                                if (hD == null && U.isDead(child)) collectUncleDesc(child, d + 1)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            collectUncleDesc(u, distance + 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                afs.forEach { 
                    if (it.id !in traversed) {
                        traversed.add(it.id)
                        collectUnclesRecursive(it, distance + 1)
                    }
                }
            }
            fathers.forEach { collectUnclesRecursive(it, 2) }
        }

        return heirs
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
                    if (hasMaleDescendant || father != null || fb != null || heirs.any { it.role == HeirRole.CONSANGUINE_BROTHER && !it.isMahjub }) {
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
                    if (hasMaleDescendant || father != null || fb != null || heirs.any { it.role == HeirRole.CONSANGUINE_BROTHER && !it.isMahjub } || heirs.any { it.role == HeirRole.BROTHER_DESCENDANT && !it.isMahjub }) {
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
                    if (hasMaleDescendant || father != null || fb != null || heirs.any { it.role == HeirRole.CONSANGUINE_BROTHER && !it.isMahjub } || heirs.any { it.role == HeirRole.BROTHER_DESCENDANT && !it.isMahjub } || heirs.any { it.role == HeirRole.PATERNAL_UNCLE && !it.isMahjub }) {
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
                    h.share = if (hasChildren) Fraction(1, 8) else Fraction(1, 4)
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
                        h.share = if (count == 1) Fraction(1, 2) else Fraction(2, 3)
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
                                h.share = if (granddaughtersCount == 1) Fraction(1, 2) else Fraction(2, 3)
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
                    h.share = if (count == 1) Fraction(1, 6) else Fraction(1, 3)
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
                        h.share = if (count == 1) Fraction(1, 2) else Fraction(2, 3)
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
                            h.share = if (count == 1) Fraction(1, 2) else Fraction(2, 3)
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
            HeirRole.BROTHER_DESCENDANT, HeirRole.PATERNAL_UNCLE, HeirRole.PATERNAL_UNCLE_DESCENDANT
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
                    else -> false
                }
            }
            if (group.isNotEmpty()) {
                if (role == HeirRole.SON || role == HeirRole.DAUGHTER) return aliveAsabah.filter { it.role == HeirRole.SON || it.role == HeirRole.DAUGHTER }
                if (role == HeirRole.SON_DESCENDANT) return aliveAsabah.filter { it.role == HeirRole.SON_DESCENDANT && it.distance == minSonDist }
                if (role == HeirRole.FULL_BROTHER || role == HeirRole.FULL_SISTER) return aliveAsabah.filter { it.role == HeirRole.FULL_BROTHER || it.role == HeirRole.FULL_SISTER }
                if (role == HeirRole.CONSANGUINE_BROTHER || role == HeirRole.CONSANGUINE_SISTER) return aliveAsabah.filter { it.role == HeirRole.CONSANGUINE_BROTHER || it.role == HeirRole.CONSANGUINE_SISTER }
                return group
            }
        }
        return emptyList()
    }

    private fun handleRadd(heirs: List<Heir>): CalculationStep {
        val spouses = heirs.filter { !it.isMahjub && (it.role == HeirRole.HUSBAND || it.role == HeirRole.WIFE) }
        val others = heirs.filter { !it.isMahjub && it.share.numerator > 0 && it.role != HeirRole.HUSBAND && it.role != HeirRole.WIFE }

        if (Global.settings.inheritanceRadd == "uthman") {
            val allRaddHeirs = heirs.filter { !it.isMahjub && it.share.numerator > 0 }
            if (allRaddHeirs.isEmpty()) return CalculationStep(StepType.RADD, 1, emptyMap())
            
            val common = allRaddHeirs.fold(1L) { acc, h -> Fraction.lcm(acc, h.share.denominator) }
            val newBase = allRaddHeirs.sumOf { it.share.numerator * (common / it.share.denominator) }
            if (newBase == 0L) return CalculationStep(StepType.RADD, 1, emptyMap())
            
            return CalculationStep(
                StepType.RADD,
                newBase,
                allRaddHeirs.associateBy({ it.person }, {
                    it.share.numerator * (common / it.share.denominator)
                })
            )
        }

        if (spouses.isEmpty()) {
            if (others.isEmpty()) return CalculationStep(StepType.RADD, 1, emptyMap())
            val common = others.fold(1L) { acc, h -> Fraction.lcm(acc, h.share.denominator) }
            val newBase = others.sumOf { it.share.numerator * (common / it.share.denominator) }
            if (newBase == 0L) return CalculationStep(StepType.RADD, 1, emptyMap())
            return CalculationStep(
                StepType.RADD,
                newBase,
                others.associateBy({ it.person }, {
                    it.share.numerator * (common / it.share.denominator)
                })
            )
        } else {
            val totalSpouseShare = spouses.fold(Fraction(0, 1)) { acc, s -> acc.add(s.share) }.simplify()

            if (others.isEmpty()) {
                // Fardan wa raddan for spouse when no other heirs
                val parts = mutableMapOf<Person, Long>()
                spouses.forEach { it.explanation = "spouse_fardan_wa_raddan" }
                parts[spouses.first().person] = 1L
                return CalculationStep(StepType.RADD, 1L, parts)
            }

            val remaining = totalSpouseShare.denominator - totalSpouseShare.numerator
            
            val commonOthers = if (others.isEmpty()) 1L else others.fold(1L) { acc, h -> Fraction.lcm(acc, h.share.denominator) }
            val othersMasalahSum = others.sumOf { it.share.numerator * (commonOthers / it.share.denominator) }
            
            val multiplier = if (othersMasalahSum == 0L) remaining else Fraction.lcm(remaining, othersMasalahSum)
            val finalBase = totalSpouseShare.denominator * (multiplier / remaining)
            
            val parts = mutableMapOf<Person, Long>()
            val spouseTotalPart = totalSpouseShare.numerator * (finalBase / totalSpouseShare.denominator)
            spouses.forEachIndexed { index, s ->
                // Put total spouse share in the first spouse; calculate() will distribute it later
                parts[s.person] = if (index == 0) spouseTotalPart else 0L
            }
            if (othersMasalahSum > 0) {
                // Others share the remainder proportionally to their fixed shares
                // Actually, in Radd with spouse, the 'others' share (multiplier) 
                // is distributed among them according to their original Radd ratio (othersMasalahSum)
                others.forEach { parts[it.person] = (it.share.numerator * (commonOthers / it.share.denominator)) * (multiplier / othersMasalahSum) }
            }
            return CalculationStep(StepType.RADD, finalBase, parts)
        }
    }

    private fun assignGroups(heirs: List<Heir>, isMushtarakah: Boolean) {
        var gid = 0
        
        fun getGroupKey(h: Heir): String {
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

        heirs.filter { !it.isMahjub && (it.share.numerator > 0 || it.isAsabah) }
            .groupBy { getGroupKey(it) }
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
    
    private fun getGroupKey(h: Heir): String {
        return when (h.role) {
            HeirRole.SON, HeirRole.DAUGHTER -> "descendants"
            HeirRole.FULL_BROTHER, HeirRole.FULL_SISTER -> "full_siblings"
            HeirRole.CONSANGUINE_BROTHER, HeirRole.CONSANGUINE_SISTER -> "cons_siblings"
            HeirRole.UTERINE_BROTHER, HeirRole.UTERINE_SISTER -> "uterine_siblings"
            HeirRole.SON_DESCENDANT -> "son_descendants_${h.distance}"
            else -> h.role.name
        }
    }

    private fun isPrioritized(role: HeirRole): Boolean {
        return role in listOf(
            HeirRole.HUSBAND, HeirRole.WIFE, HeirRole.MOTHER, HeirRole.FATHER,
            HeirRole.PATERNAL_GRANDFATHER, HeirRole.GRANDMOTHER,
            HeirRole.UTERINE_BROTHER, HeirRole.UTERINE_SISTER
        )
    }
}
