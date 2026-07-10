package app.familyirth

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.familyirth.util.InheritanceVerifier
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import android.util.Log

@RunWith(AndroidJUnit4::class)
class InheritanceBulkTest {
    @Test
    fun runBulkVerification() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        runBlocking {
            Log.d("InheritanceBulkTest", "Populating test cases...")
            TestCasesPopulator.populate()
            Log.d("InheritanceBulkTest", "Starting bulk verification...")
            InheritanceVerifier.verifyAll(appContext)
        }
    }
}
