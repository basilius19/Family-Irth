package app.familygem

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import app.familygem.constant.Extra
import app.familygem.databinding.NewTreeActivityBinding
import app.familygem.util.FileUtil
import app.familygem.util.TreeUtil
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.apache.commons.io.FileUtils
import org.folg.gedcom.model.Gedcom
import org.folg.gedcom.parser.JsonParser
import java.io.File

class NewTreeActivity : BaseActivity(R.string.new_tree) {

    private var currentPath: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent(NewTreeActivityBinding.inflate(layoutInflater).root)
        currentPath = intent.getStringExtra(Extra.PATH)
        val referrer = Global.settings.referrer // DateID coming from a sharing
        val dateIdExists = referrer != null && referrer.matches("\\d{14}".toRegex())

        // Downloads the shared tree
        val downloadShared = findViewById<Button>(R.id.new_download_shared)
        if (dateIdExists) // Doesn't need any permissions because it unpacks only into the app's external storage
            downloadShared.setOnClickListener {
                progressView.visibility = View.VISIBLE
                TreeUtil.launchDownloadSharedTree(
                    lifecycleScope, this, referrer, progressView, currentPath,
                    { startActivity(Intent(this, TreesActivity::class.java)) }, { progressView.visibility = View.GONE })
            }
        else downloadShared.visibility = View.GONE

        // Creates an empty tree
        val emptyTree = findViewById<Button>(R.id.new_empty_tree)
        if (dateIdExists) {
            emptyTree.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.primary_light))
        }
        emptyTree.setOnClickListener {
            val dialogView = LayoutInflater.from(this).inflate(R.layout.tree_title_dialog, null)
            val builder = AlertDialog.Builder(this)
            builder.setView(dialogView).setTitle(R.string.title)
            val suggestion = dialogView.findViewById<TextView>(R.id.treeTitle_suggestion)
            suggestion.setText(R.string.modify_later)
            suggestion.visibility = View.VISIBLE
            val editTitle = dialogView.findViewById<EditText>(R.id.treeTitle_edit)
            builder.setPositiveButton(R.string.create) { _, _ -> createNewTree(editTitle.text.toString().trim()) }
                .setNeutralButton(R.string.cancel, null).create().show()
            // Intercepts the DONE button on the keyboard
            editTitle.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) {
                    createNewTree(editTitle.text.toString().trim())
                    return@setOnEditorActionListener true // Completes saving actions
                }
                false // Any other action (which don't exist)
            }
            dialogView.postDelayed({
                editTitle.requestFocus()
                val inputMethodManager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                inputMethodManager.showSoftInput(editTitle, InputMethodManager.SHOW_IMPLICIT)
            }, 300)
        }

        // Downloads the Simpsons example tree
        findViewById<Button>(R.id.new_download_example).setOnClickListener { button ->
            val options = arrayOf(getString(R.string.simpsons_tree), getString(R.string.test_cases))
            AlertDialog.Builder(this)
                .setTitle(R.string.download_example)
                .setItems(options) { _, which ->
                    when (which) {
                        0 -> { // Simpsons
                            button.isEnabled = false
                            progressView.visibility = View.VISIBLE
                            lifecycleScope.launch(IO) { downloadExample(button as Button) }
                        }
                        1 -> { // Test Cases
                            progressView.visibility = View.VISIBLE
                            lifecycleScope.launch {
                                app.nasab.TestCasesPopulator.populate()
                                startActivity(Intent(this@NewTreeActivity, TreesActivity::class.java))
                                progressView.visibility = View.GONE
                            }
                        }
                    }
                }
                .show()
        }

        /** Tries to recover a ZIP backup chosen with SAF. */
        val backupResultLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val uri = result.data?.data
                if (uri != null) {
                    progressView.visibility = View.VISIBLE
                    TreeUtil.launchUnzipTree(lifecycleScope, this, null, uri, progressView, currentPath, {
                        startActivity(Intent(this, TreesActivity::class.java))
                        /* TODO: In the strange case that the same tree suggested by the referrer is imported with a ZIP backup,
                                 we should cancel the referrer:
                        val dateId = Exporter.extractFilename(uri) // Which however is not static
                        if( Global.settings.referrer.equals(dateId) ) {
                            Global.settings.referrer = null
                            Global.settings.save()
                        }*/
                    }, { progressView.visibility = View.GONE })
                } else Toast.makeText(this@NewTreeActivity, R.string.cant_understand_uri, Toast.LENGTH_LONG).show()
            }
        }
        findViewById<Button>(R.id.new_recover_backup).setOnClickListener {
            val mimeTypes = FileUtil.zipMimeTypes
            val intent = Intent(Intent.ACTION_GET_CONTENT)
                .setType(mimeTypes[0])
                .putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
            backupResultLauncher.launch(intent)
        }

        /** Imports a GEDCOM file chosen with SAF. */
        val gedcomResultLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val uri = result.data?.data
                if (uri != null) {
                    progressView.visibility = View.VISIBLE
                    lifecycleScope.launch(IO) {
                        TreeUtil.importGedcom(this@NewTreeActivity, uri, currentPath, {
                            // Successful import
                            onBackPressedDispatcher.onBackPressed()
                        }, { // Unsuccessful import
                            progressView.visibility = View.GONE
                        })
                    }
                }
            }
        }
        findViewById<Button>(R.id.new_import_gedcom).setOnClickListener {
            val mimeTypes = FileUtil.gedcomMimeTypes
            val intent = Intent(Intent.ACTION_GET_CONTENT)
                .setType(mimeTypes[0])
                .putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
            gedcomResultLauncher.launch(intent)
        }
    }

    /** Creates a brand new tree with the provided title. */
    private fun createNewTree(title: String) {
        val num = Global.settings.max() + 1
        val jsonFile = File(filesDir, "$num.json")
        Global.gc = Gedcom()
        Global.gc.header = TreeUtil.createHeader(jsonFile.name)
        Global.gc.createIndexes()
        val parser = JsonParser()
        try {
            FileUtils.writeStringToFile(jsonFile, parser.toJson(Global.gc), "UTF-8")
        } catch (e: Exception) {
            Toast.makeText(this, e.localizedMessage, Toast.LENGTH_LONG).show()
            return
        }
        Global.settings.addTree(Settings.Tree(num, title, 0, 0, null, null, null, 0, currentPath, null))
        Global.settings.openTree = num
        Global.settings.save()
        onBackPressedDispatcher.onBackPressed()
        Toast.makeText(this, R.string.tree_created, Toast.LENGTH_LONG).show()
    }

    /** Unzips the Simpsons ZIP file from assets into the app's external cache. */
    private suspend fun downloadExample(downloadButton: Button) {
        val zipFile = File(externalCacheDir, "the Simpsons.zip")

        try {
            val assetName = assets.list("")?.find { it.contains("Simpsons", ignoreCase = true) && it.endsWith(".zip") }
                ?: throw Exception("Simpsons asset not found")

            assets.open(assetName).use { input ->
                if (zipFile.exists()) zipFile.delete()
                zipFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            
            // Using a slightly different approach to avoid common crash points
            withContext(Main) {
                TreeUtil.launchUnzipTree(
                    lifecycleScope, this@NewTreeActivity, zipFile, null, progressView, currentPath,
                    { startActivity(Intent(this@NewTreeActivity, TreesActivity::class.java)) },
                    { progressView.visibility = View.GONE; downloadButton.isEnabled = true })
            }
        } catch (e: Exception) {
            withContext(Main) {
                progressView.visibility = View.GONE
                downloadButton.isEnabled = true
                Toast.makeText(this@NewTreeActivity, R.string.something_wrong, Toast.LENGTH_LONG).show()
            }
        }
    }

    // Back arrow in the toolbar like the hardware one
    override fun onOptionsItemSelected(i: MenuItem): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }
}
