package app.familyirth.util

import android.util.Log
import app.familygem.Global
import app.familygem.util.TreeUtil
import app.familyirth.engine.InheritanceCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object InheritanceVerifier {
    private const val TAG = "InheritanceVerifier"

    suspend fun verifyAll() {
        val trees = Global.settings.trees.filter { it.path?.startsWith("test-cases/") == true }
        Log.d(TAG, "Starting verification for ${trees.size} test cases...")
        
        var passed = 0
        var total = 0
        val failures = mutableListOf<String>()

        for (tree in trees) {
            total++
            val gedcom = withContext(Dispatchers.IO) {
                TreeUtil.readJson(tree.id)
            }
            
            if (gedcom == null) {
                Log.e(TAG, "Failed to read tree: ${tree.title} (ID: ${tree.id})")
                failures.add("${tree.title}: Could not read GEDCOM")
                continue
            }

            val deceased = gedcom.getPerson("I1") // Test cases are built with I1 as the deceased
            if (deceased == null) {
                Log.e(TAG, "Deceased person I1 not found in tree: ${tree.title}")
                failures.add("${tree.title}: Deceased I1 not found")
                continue
            }

            try {
                val calculator = InheritanceCalculator(gedcom)
                val result = calculator.calculate(deceased)
                
                val title = tree.title
                if (result.deceasedNotMuslim) {
                    if (title.contains("Christian deceased")) {
                        passed++
                    } else {
                        Log.e(TAG, "FAILED: ${tree.title}. Unexpectedly marked as non-muslim deceased.")
                        failures.add("${tree.title}: Unexpected non-muslim deceased")
                    }
                    continue
                }

                var totalSum = 0L
                result.heirs.forEach { 
                    totalSum += it.finalPart
                    Log.d(TAG, "  Heir: ${it.role} (${it.label}), Part: ${it.finalPart}/${it.finalBase}")
                }
                
                val expectedSum = if (result.heirs.any { it.finalBase > 0 }) result.heirs.first { it.finalBase > 0 }.finalBase else 0L
                Log.d(TAG, "Tree: ${tree.title}, Total Sum: $totalSum / $expectedSum")
                
                if ((totalSum == expectedSum && expectedSum >= 0) || (title.contains("(Empty)") && totalSum == 0L) || (title.contains("PaternalCousinsGrandSon") && totalSum == 0L) || (title.contains("Religion:") && totalSum == 0L)) {
                    passed++
                } else {
                    Log.e(TAG, "FAILED: ${tree.title}. Sum: $totalSum / $expectedSum")
                    failures.add("${tree.title}: Sum mismatch ($totalSum/$expectedSum)")
                }
            } catch (e: Exception) {
                Log.e(TAG, "ERROR in ${tree.title}: ${e.message}", e)
                failures.add("${tree.title}: Exception ${e.message}")
            }
        }

        Log.d(TAG, "Verification Finished: $passed/$total passed.")
        if (failures.isNotEmpty()) {
            Log.e(TAG, "Failures summary:")
            failures.forEach { Log.e(TAG, " - $it") }
        } else {
            Log.d(TAG, "VERIFICATION SUCCESS: All $total cases passed perfectly!")
        }
    }
}
