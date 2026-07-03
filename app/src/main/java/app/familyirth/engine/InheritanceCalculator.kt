package app.familyirth.engine

import org.folg.gedcom.model.Gedcom
import org.folg.gedcom.model.Person
import app.familygem.U
import app.familygem.util.getSpouses
import app.familygem.util.sex

class InheritanceCalculator(val gedcom: Gedcom) {

    enum class HeirRole {
        HUSBAND, WIFE, FATHER, MOTHER, SON, DAUGHTER,
        FULL_BROTHER, FULL_SISTER,
        CONSANGUINE_BROTHER, CONSANGUINE_SISTER,
        UTERINE_BROTHER, UTERINE_SISTER,
        DISTANT_RELATIVE
    }

    data class Heir(
        val person: Person,
        val role: HeirRole,
        var share: Fraction = Fraction(0, 1),
        var isAsabah: Boolean = false,
        var isMahjub: Boolean = false,
        var groupId: Int = -1 // To identify heirs sharing the same part (e.g. wives, daughters)
    )

    data class Fraction(val numerator: Long, val denominator: Long) {
        fun add(other: Fraction): Fraction {
            val commonDenominator = lcm(this.denominator, other.denominator)
            val newNumerator = this.numerator * (commonDenominator / this.denominator) +
                               other.numerator * (commonDenominator / other.denominator)
            return Fraction(newNumerator, commonDenominator).simplify()
        }

        fun simplify(): Fraction {
            if (numerator == 0L) return Fraction(0, 1)
            val common = gcd(Math.abs(numerator), Math.abs(denominator))
            return Fraction(numerator / common, denominator / common)
        }

        companion object {
            fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
            fun lcm(a: Long, b: Long): Long = if (a == 0L || b == 0L) 0L else Math.abs(a * b) / gcd(a, b)
        }
    }

    enum class StepType { ASL, AWL, RADD, ASABAH, TASHIH }

    data class CalculationStep(
        val type: StepType,
        val base: Long,
        val heirParts: Map<Person, Long>
    )

    data class CalculationResult(
        val steps: List<CalculationStep>,
        val heirs: List<HeirShare>
    )

    data class HeirShare(
        val person: Person,
        val role: HeirRole,
        val label: String, // "1/2", "Residue", "Mahjub"
        val partInAsl: Long,
        val finalPart: Long,
        val finalBase: Long,
        val groupId: Int
    )

    fun calculate(deceased: Person): CalculationResult {
        val heirs = identifyHeirs(deceased)
        val hasChildren = heirs.any { it.role == HeirRole.SON || it.role == HeirRole.DAUGHTER }
        val steps = mutableListOf<CalculationStep>()

        // 1. Initial Fixed Shares
        assignFixedShares(heirs, hasChildren)
        
        // Grouping logic for display
        assignGroups(heirs)

        // Calculate initial Asl
        var asl = 1L
        heirs.filter { it.share.numerator > 0 }.forEach {
            asl = Fraction.lcm(asl, it.share.denominator)
        }
        steps.add(CalculationStep(StepType.ASL, asl, heirs.associate { it.person to (it.share.numerator * (asl / it.share.denominator)) }))

        // 2. Handle Awl / Radd / Asabah
        var totalFixed = Fraction(0, 1)
        heirs.forEach { totalFixed = totalFixed.add(it.share) }

        if (totalFixed.numerator > totalFixed.denominator) {
            asl = totalFixed.numerator
            heirs.forEach { it.share = Fraction(it.share.numerator * (asl / it.share.denominator), asl) }
            steps.add(CalculationStep(StepType.AWL, asl, heirs.associate { it.person to it.share.numerator }))
        } else if (totalFixed.numerator < totalFixed.denominator) {
            val hasAsabah = checkAsabahPresence(heirs, hasChildren)
            if (hasAsabah) {
                distributeAsabahLogic(heirs, totalFixed, hasChildren)
                asl = heirs.filter { it.share.numerator > 0 }.fold(1L) { acc, h -> Fraction.lcm(acc, h.share.denominator) }
                steps.add(CalculationStep(StepType.ASABAH, asl, heirs.associate { it.person to (it.share.numerator * (asl / it.share.denominator)) }))
            } else {
                val raddResult = handleRadd(heirs, totalFixed, hasChildren)
                asl = raddResult.base
                steps.add(CalculationStep(StepType.RADD, asl, raddResult.heirParts))
                heirs.forEach { h -> 
                    val p = raddResult.heirParts[h.person] ?: 0L
                    h.share = Fraction(p, asl)
                }
            }
        }

        // 3. Tashih (Rectification)
        var tashihMultiplier = 1L
        heirs.groupBy { it.role }.forEach { (role, group) ->
            if (group.size > 1) {
                val totalGroupParts = group.sumOf { it.share.numerator }
                val count = group.size.toLong()
                val common = Fraction.gcd(totalGroupParts, count)
                val requiredFactor = count / common
                tashihMultiplier = Fraction.lcm(tashihMultiplier, requiredFactor)
            }
        }

        if (tashihMultiplier > 1) {
            asl *= tashihMultiplier
            heirs.forEach { it.share = Fraction(it.share.numerator * tashihMultiplier, asl) }
            steps.add(CalculationStep(StepType.TASHIH, asl, heirs.associate { it.person to it.share.numerator }))
        }

        val finalShares = heirs.map {
            HeirShare(
                it.person, it.role, 
                getShareLabel(it, hasChildren, heirs),
                it.share.numerator / (if (tashihMultiplier > 0) tashihMultiplier else 1L),
                it.share.numerator,
                asl,
                it.groupId
            )
        }

        return CalculationResult(steps, finalShares)
    }

    private fun assignGroups(heirs: List<Heir>) {
        var nextGroupId = 0
        heirs.groupBy { it.role }.forEach { (role, group) ->
            if (group.size > 1) {
                val gid = nextGroupId++
                group.forEach { it.groupId = gid }
            }
        }
    }

    private fun getShareLabel(heir: Heir, hasChildren: Boolean, all: List<Heir>): String {
        if (heir.isMahjub) return "Maḥjūb"
        if (heir.role == HeirRole.DISTANT_RELATIVE) {
            return if (heir.share.numerator > 0) "Dhawū al-Arḥām" else "Maḥjūb"
        }
        if (heir.isAsabah && heir.share.numerator > 0) {
            val fixed = getOriginalFixedShare(heir, hasChildren, all)
            return if (fixed.numerator > 0) "${fixed.numerator}/${fixed.denominator} + Reste" else "Reste"
        }
        val f = getOriginalFixedShare(heir, hasChildren, all)
        return if (f.numerator > 0) "${f.numerator}/${f.denominator}" else "-"
    }

    private fun getOriginalFixedShare(heir: Heir, hasChildren: Boolean, all: List<Heir>): Fraction {
        return when (heir.role) {
            HeirRole.HUSBAND -> if (hasChildren) Fraction(1, 4) else Fraction(1, 2)
            HeirRole.WIFE -> if (hasChildren) Fraction(1, 8) else Fraction(1, 4)
            HeirRole.MOTHER -> {
                val sibs = all.count { it.role in listOf(HeirRole.FULL_BROTHER, HeirRole.FULL_SISTER, HeirRole.CONSANGUINE_BROTHER, HeirRole.CONSANGUINE_SISTER, HeirRole.UTERINE_BROTHER, HeirRole.UTERINE_SISTER) }
                if (hasChildren || sibs >= 2) Fraction(1, 6) else Fraction(1, 3)
            }
            HeirRole.FATHER -> Fraction(1, 6)
            HeirRole.DAUGHTER -> {
                val daughters = all.filter { it.role == HeirRole.DAUGHTER }
                if (all.none { it.role == HeirRole.SON }) {
                    if (daughters.size == 1) Fraction(1, 2) else Fraction(2, 3)
                } else Fraction(0, 1)
            }
            HeirRole.UTERINE_BROTHER, HeirRole.UTERINE_SISTER -> {
                val uters = all.filter { it.role == HeirRole.UTERINE_BROTHER || it.role == HeirRole.UTERINE_SISTER }
                if (uters.size == 1) Fraction(1, 6) else Fraction(1, 3)
            }
            else -> Fraction(0, 1)
        }
    }

    private fun assignFixedShares(heirs: List<Heir>, hasChildren: Boolean) {
        val husbands = heirs.filter { it.role == HeirRole.HUSBAND }
        husbands.forEach { it.share = if (hasChildren) Fraction(1, 4) else Fraction(1, 2) }
        
        val wives = heirs.filter { it.role == HeirRole.WIFE }
        if (wives.isNotEmpty()) {
            val totalWivesShare = if (hasChildren) Fraction(1, 8) else Fraction(1, 4)
            wives.forEach { it.share = Fraction(totalWivesShare.numerator, totalWivesShare.denominator * wives.size) }
        }

        val mother = heirs.find { it.role == HeirRole.MOTHER }
        val siblingCount = heirs.count { it.role in listOf(HeirRole.FULL_BROTHER, HeirRole.FULL_SISTER, HeirRole.CONSANGUINE_BROTHER, HeirRole.CONSANGUINE_SISTER, HeirRole.UTERINE_BROTHER, HeirRole.UTERINE_SISTER) }
        mother?.let {
            it.share = if (hasChildren || siblingCount >= 2) Fraction(1, 6) else Fraction(1, 3)
        }

        val father = heirs.find { it.role == HeirRole.FATHER }
        father?.let { f ->
            if (heirs.any { it.role == HeirRole.SON }) {
                f.share = Fraction(1, 6)
                f.isAsabah = false
            } else if (hasChildren) {
                f.share = Fraction(1, 6)
                f.isAsabah = true
            } else {
                f.share = Fraction(0, 1)
                f.isAsabah = true
            }
        }

        val daughters = heirs.filter { it.role == HeirRole.DAUGHTER }
        val sons = heirs.filter { it.role == HeirRole.SON }
        if (sons.isEmpty() && daughters.isNotEmpty()) {
            val share = if (daughters.size == 1) Fraction(1, 2) else Fraction(2, 3)
            daughters.forEach { it.share = Fraction(share.numerator, share.denominator * daughters.size) }
        } else if (sons.isNotEmpty()) {
            daughters.forEach { 
                it.share = Fraction(0, 1)
                it.isAsabah = true
            }
            sons.forEach {
                it.share = Fraction(0, 1)
                it.isAsabah = true
            }
        }

        if (!hasChildren && father == null) {
            val uterineSiblings = heirs.filter { it.role == HeirRole.UTERINE_BROTHER || it.role == HeirRole.UTERINE_SISTER }
            if (uterineSiblings.isNotEmpty()) {
                val totalUterineShare = if (uterineSiblings.size == 1) Fraction(1, 6) else Fraction(1, 3)
                uterineSiblings.forEach { it.share = Fraction(totalUterineShare.numerator, totalUterineShare.denominator * uterineSiblings.size) }
            }
        } else {
            heirs.filter { it.role == HeirRole.UTERINE_BROTHER || it.role == HeirRole.UTERINE_SISTER }.forEach { it.isMahjub = true }
        }
        
        // Basic Siblings exclusion
        if (hasChildren || father != null) {
            heirs.filter { it.role in listOf(HeirRole.FULL_BROTHER, HeirRole.FULL_SISTER, HeirRole.CONSANGUINE_BROTHER, HeirRole.CONSANGUINE_SISTER) }.forEach { 
                if (it.share.numerator == 0L) it.isMahjub = true 
            }
        }
    }

    private fun checkAsabahPresence(heirs: List<Heir>, hasChildren: Boolean): Boolean {
        return heirs.any { it.isAsabah } || 
               (!hasChildren && heirs.any { it.role in listOf(HeirRole.FULL_BROTHER, HeirRole.FULL_SISTER, HeirRole.CONSANGUINE_BROTHER, HeirRole.CONSANGUINE_SISTER) })
    }

    private fun distributeAsabahLogic(heirs: List<Heir>, totalFixed: Fraction, hasChildren: Boolean) {
        val residue = Fraction(totalFixed.denominator - totalFixed.numerator, totalFixed.denominator)
        val sons = heirs.filter { it.role == HeirRole.SON }
        val daughters = heirs.filter { it.role == HeirRole.DAUGHTER }
        val father = heirs.find { it.role == HeirRole.FATHER }

        if (sons.isNotEmpty()) {
            distributeAsabah(sons + daughters, residue)
        } else if (father != null && father.isAsabah) {
            father.share = father.share.add(residue)
        } else if (!hasChildren) {
            val fullSiblings = heirs.filter { it.role == HeirRole.FULL_BROTHER || it.role == HeirRole.FULL_SISTER }
            if (fullSiblings.isNotEmpty()) {
                fullSiblings.forEach { it.isAsabah = true }
                distributeAsabah(fullSiblings, residue)
            } else {
                val consanguineSiblings = heirs.filter { it.role == HeirRole.CONSANGUINE_BROTHER || it.role == HeirRole.CONSANGUINE_SISTER }
                consanguineSiblings.forEach { it.isAsabah = true }
                distributeAsabah(consanguineSiblings, residue)
            }
        }
    }

    private fun handleRadd(heirs: List<Heir>, totalFixed: Fraction, hasChildren: Boolean): CalculationStep {
        val spouses = heirs.filter { it.role == HeirRole.HUSBAND || it.role == HeirRole.WIFE }
        val others = heirs.filter { it.share.numerator > 0 && it.role != HeirRole.HUSBAND && it.role != HeirRole.WIFE }
        val distantRelatives = heirs.filter { it.role == HeirRole.DISTANT_RELATIVE }

        // If no Fard heirs (except spouse), remainder goes to Distant Relatives (Dhawu al-Arham)
        if (others.isEmpty() && distantRelatives.isNotEmpty()) {
            val spouse = spouses.firstOrNull()
            val totalSpouseShare = if (spouse == null) Fraction(0, 1)
            else if (spouse.role == HeirRole.HUSBAND) (if (hasChildren) Fraction(1, 4) else Fraction(1, 2))
            else (if (hasChildren) Fraction(1, 8) else Fraction(1, 4))

            val remainingNumerator = totalSpouseShare.denominator - totalSpouseShare.numerator
            val base = totalSpouseShare.denominator * distantRelatives.size.toLong()

            val parts = mutableMapOf<Person, Long>()
            // Divide spouse share if multiple wives
            spouses.forEach { parts[it.person] = (totalSpouseShare.numerator * distantRelatives.size.toLong()) / spouses.size }
            distantRelatives.forEach { parts[it.person] = remainingNumerator }
            return CalculationStep(StepType.RADD, base, parts)
        }

        if (spouses.isEmpty()) {
            if (others.isEmpty()) return CalculationStep(StepType.RADD, 1, emptyMap())
            val commonDenom = others.fold(1L) { acc, h -> Fraction.lcm(acc, h.share.denominator) }
            val newBase = others.sumOf { it.share.numerator * (commonDenom / it.share.denominator) }
            return CalculationStep(StepType.RADD, newBase, others.associate { it.person to it.share.numerator * (commonDenom / it.share.denominator) })
        } else {
            val spouse = spouses[0]
            val totalSpouseShare = if (spouse.role == HeirRole.HUSBAND) (if (hasChildren) Fraction(1, 4) else Fraction(1, 2))
                                   else (if (hasChildren) Fraction(1, 8) else Fraction(1, 4))
            val remaining = totalSpouseShare.denominator - totalSpouseShare.numerator
            
            if (others.isEmpty()) {
                // No others and no distant relatives (handled above), spouse takes their fixed share
                return CalculationStep(StepType.RADD, totalSpouseShare.denominator, spouses.associate { it.person to totalSpouseShare.numerator / spouses.size })
            }

            val commonDenomOthers = others.fold(1L) { acc, h -> Fraction.lcm(acc, h.share.denominator) }
            val othersMasalahSum = others.sumOf { it.share.numerator * (commonDenomOthers / it.share.denominator) }
            val multiplier = Fraction.lcm(remaining, othersMasalahSum)
            val finalBase = totalSpouseShare.denominator * (multiplier / remaining)
            
            val parts = mutableMapOf<Person, Long>()
            spouses.forEach { parts[it.person] = (totalSpouseShare.numerator * (finalBase / totalSpouseShare.denominator)) / spouses.size }
            others.forEach { parts[it.person] = (it.share.numerator * (commonDenomOthers / it.share.denominator)) * (multiplier / othersMasalahSum) }
            return CalculationStep(StepType.RADD, finalBase, parts)
        }
    }

    private fun distributeAsabah(heirs: List<Heir>, residue: Fraction) {
        if (heirs.isEmpty()) return
        var totalUnits = 0L
        heirs.forEach { totalUnits += if (it.role in listOf(HeirRole.SON, HeirRole.FULL_BROTHER, HeirRole.CONSANGUINE_BROTHER)) 2 else 1 }
        heirs.forEach {
            val units = if (it.role in listOf(HeirRole.SON, HeirRole.FULL_BROTHER, HeirRole.CONSANGUINE_BROTHER)) 2 else 1
            it.share = it.share.add(Fraction(units * residue.numerator, totalUnits * residue.denominator))
        }
    }

    private fun identifyHeirs(deceased: Person): List<Heir> {
        val potentialHeirs = mutableListOf<Heir>()
        val addedIds = mutableSetOf<String>()
        addedIds.add(deceased.id)

        fun addHeir(p: Person, role: HeirRole) {
            if (p.id !in addedIds && !U.isDead(p)) {
                potentialHeirs.add(Heir(p, role))
                addedIds.add(p.id)
            }
        }

        deceased.getSpouseFamilies(gedcom).forEach { family ->
            family.getSpouses(gedcom).filter { it != deceased }.forEach { spouse ->
                val role = if (spouse.sex.isFemale()) HeirRole.WIFE else HeirRole.HUSBAND
                addHeir(spouse, role)
            }
        }
        deceased.getParentFamilies(gedcom).forEach { family ->
            family.getSpouses(gedcom).forEach { parent ->
                val role = if (parent.sex.isFemale()) HeirRole.MOTHER else HeirRole.FATHER
                addHeir(parent, role)
            }
        }
        deceased.getSpouseFamilies(gedcom).forEach { family ->
            family.getChildren(gedcom).forEach { child ->
                val role = if (child.sex.isFemale()) HeirRole.DAUGHTER else HeirRole.SON
                addHeir(child, role)
            }
        }
        val parentFamilies = deceased.getParentFamilies(gedcom)
        val fathers = parentFamilies.flatMap { it.getSpouses(gedcom) }.filter { it.sex.isMale() }.distinct()
        val mothers = parentFamilies.flatMap { it.getSpouses(gedcom) }.filter { it.sex.isFemale() }.distinct()
        val allSiblings = mutableSetOf<Person>()
        (fathers + mothers).forEach { parent ->
            parent.getSpouseFamilies(gedcom).forEach { family ->
                family.getChildren(gedcom).forEach { sibling ->
                    if (sibling != deceased && !U.isDead(sibling)) allSiblings.add(sibling)
                }
            }
        }
        allSiblings.forEach { sibling ->
            val siblingParents = sibling.getParentFamilies(gedcom).flatMap { it.getSpouses(gedcom) }
            val sharesFather = fathers.any { it in siblingParents }
            val sharesMother = mothers.any { it in siblingParents }
            val role = when {
                sharesFather && sharesMother -> if (sibling.sex.isFemale()) HeirRole.FULL_SISTER else HeirRole.FULL_BROTHER
                sharesFather -> if (sibling.sex.isFemale()) HeirRole.CONSANGUINE_SISTER else HeirRole.CONSANGUINE_BROTHER
                sharesMother -> if (sibling.sex.isFemale()) HeirRole.UTERINE_SISTER else HeirRole.UTERINE_BROTHER
                else -> null
            }
            role?.let { addHeir(sibling, it) }
        }

        // Catch-all for Distant Relatives (Dhawu al-Arham)
        findAllBloodRelatives(deceased).forEach { relative ->
            addHeir(relative, HeirRole.DISTANT_RELATIVE)
        }

        return potentialHeirs
    }

    private fun findAllBloodRelatives(person: Person): Set<Person> {
        val ancestors = mutableSetOf<Person>()
        val ancestorIds = mutableSetOf<String>()
        val queue = mutableListOf(person)
        var head = 0
        while (head < queue.size) {
            val p = queue[head++]
            p.getParentFamilies(gedcom).forEach { fam ->
                fam.getHusbands(gedcom).forEach { if (it.id !in ancestorIds) { ancestorIds.add(it.id); ancestors.add(it); queue.add(it) } }
                fam.getWives(gedcom).forEach { if (it.id !in ancestorIds) { ancestorIds.add(it.id); ancestors.add(it); queue.add(it) } }
            }
        }

        val bloodRelatives = mutableSetOf<Person>()
        val dq = ancestors.toMutableList()
        dq.add(person)
        val visited = mutableSetOf<String>()
        dq.forEach { visited.add(it.id) }

        head = 0
        while (head < dq.size) {
            val p = dq[head++]
            if (p.id != person.id) bloodRelatives.add(p)
            p.getSpouseFamilies(gedcom).forEach { fam ->
                fam.getChildren(gedcom).forEach { child ->
                    if (child.id !in visited) {
                        visited.add(child.id)
                        dq.add(child)
                    }
                }
            }
        }
        return bloodRelatives
    }
}
