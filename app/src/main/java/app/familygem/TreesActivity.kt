package app.familygem

import android.content.DialogInterface
import android.content.Intent
import android.os.Build
import android.util.Log
import android.os.Bundle
import android.view.DragEvent
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.Toolbar
import androidx.core.content.res.ResourcesCompat
import androidx.core.net.toUri
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import app.familygem.constant.Extra
import app.familygem.constant.FileType
import app.familygem.main.MainActivity
import app.familygem.merge.MergeActivity
import app.familygem.share.SharingActivity
import app.familygem.util.*
import app.familygem.util.Util.confirmDelete
import app.familygem.visitor.MediaList
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import kotlinx.coroutines.Dispatchers.Default
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.folg.gedcom.model.*
import java.io.File

/** Second activity visible in the app, listing all available trees. */
class TreesActivity : AppCompatActivity() {
    private var currentPath: String? = null // null means root, otherwise ends with /
    private lateinit var treeList: MutableList<Map<String, String>>
    private lateinit var adapter: SimpleAdapter
    private lateinit var bar: Toolbar
    lateinit var progress: ProgressView
    private lateinit var welcome: FabPopup
    private lateinit var exporter: Exporter
    private var autoOpenedTree = false 
    private var draggedTreeId = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.trees_activity)
        val listView = findViewById<ListView>(R.id.trees_list)
        progress = findViewById(R.id.trees_progress)
        welcome = FabPopup(this, findViewById(R.id.fab_box), R.string.tap_add_tree)
        exporter = Exporter(this, progress)

        if (savedInstanceState != null) {
            autoOpenedTree = savedInstanceState.getBoolean("autoOpenedTree")
            currentPath = savedInstanceState.getString("currentPath")
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentPath != null) {
                    goUpFolder()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        lifecycleScope.launch {
            Log.d("TreesActivity", "Populating test cases...")
            app.familyirth.TestCasesPopulator.populate()
            Log.d("TreesActivity", "Population finished.")
            withContext(Main) {
                updateList()
            }
            // Trigger automatic verification
            app.familyirth.util.InheritanceVerifier.verifyAll()
        }

        // At very first startup
        val referrer = Global.settings.referrer
        if (referrer != null && referrer == "start") retrieveReferrer()
        else if (referrer != null && referrer.matches("\\d{14}".toRegex())) {
            showSharedTreeDialog(referrer) {}
        } 
        else if (Global.settings.trees.isEmpty()) welcome.show()

        InsetsUtil(listView.rootView) {
            listView.updatePadding(it.left, it.top, it.right, it.bottom + getResources().getDimension(R.dimen.bottom_padding).toInt())
            findViewById<View>(R.id.fab_box).updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = it.left; rightMargin = it.right; bottomMargin = it.bottom
            }
        }

        if (Global.settings.trees == null) return
        treeList = ArrayList()
        adapter = object : SimpleAdapter(
            this, treeList, R.layout.tree_view, arrayOf("title", "data"), intArrayOf(R.id.tree_title, R.id.tree_data)
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val treeView = super.getView(position, convertView, parent)
                val treeLayout = treeView.findViewById<RelativeLayout>(R.id.tree_layout)
                val titleView = treeLayout.findViewById<TextView>(R.id.tree_title)
                titleView.setTextColor(ResourcesCompat.getColor(resources, R.color.text, null))
                val detailView = treeLayout.findViewById<TextView>(R.id.tree_data)
                detailView.setTextColor(ResourcesCompat.getColor(resources, R.color.gray_text, null))
                
                val item = treeList[position]
                val type = item["type"]
                val title = item["title"]!!
                val data = item["data"]!!

                if (type == "folder") {
                    treeLayout.setBackgroundColor(ResourcesCompat.getColor(resources, R.color.back_element, null))
                    titleView.text = title
                    detailView.text = data
                    
                    val isUpFolder = title == "📁 .."
                    val menuButton = treeView.findViewById<ImageButton>(R.id.tree_menu)
                    if (isUpFolder) {
                        menuButton.visibility = View.GONE
                    } else {
                        menuButton.visibility = View.VISIBLE
                        menuButton.setOnClickListener { view ->
                            val cleanName = title.removePrefix("📁 ")
                            val folderPath = (currentPath ?: "") + cleanName + "/"
                            val popup = PopupMenu(this@TreesActivity, view)
                            val menu = popup.menu
                            menu.add(0, 0, 0, R.string.rename_folder)
                            menu.add(0, 1, 0, R.string.move_folder_to)
                            menu.add(0, 2, 0, R.string.delete)
                            popup.setOnMenuItemClickListener { menuItem ->
                                when (menuItem.itemId) {
                                    0 -> renameFolder(folderPath, cleanName)
                                    1 -> moveFolder(folderPath, cleanName)
                                    2 -> deleteFolder(folderPath)
                                }
                                true
                            }
                            popup.show()
                        }
                    }
                    return treeView
                }
                
                val treeId = item["id"]!!.toInt()
                treeView.findViewById<ImageButton>(R.id.tree_menu).visibility = View.VISIBLE
                
                val tree = Global.settings.getTree(treeId)
                val derived = tree.grade == 20
                val exhausted = tree.grade == 30
                
                if (derived) {
                    treeLayout.setBackgroundColor(ResourcesCompat.getColor(resources, R.color.accent_medium, null))
                } else if (exhausted) {
                    treeLayout.setBackgroundColor(ResourcesCompat.getColor(resources, R.color.consumed, null))
                    titleView.setTextColor(ResourcesCompat.getColor(resources, R.color.gray_text, null))
                } else {
                    treeLayout.setBackgroundColor(ResourcesCompat.getColor(resources, R.color.back_element, null))
                }

                treeLayout.visibility = if (treeId == draggedTreeId) View.INVISIBLE else View.VISIBLE
                
                treeView.findViewById<ImageButton>(R.id.tree_menu).setOnClickListener { view: View ->
                    val exists = File(filesDir, "$treeId.json").exists()
                    val popup = PopupMenu(this@TreesActivity, view)
                    val menu = popup.menu
                    if (treeId == Global.settings.openTree && Global.shouldSave)
                        menu.add(0, -1, 0, R.string.save)
                    if (Global.settings.expert && (derived || exhausted))
                        menu.add(0, 0, 0, R.string.open)
                    if (!exhausted || Global.settings.expert)
                        menu.add(0, 1, 0, R.string.info)
                    if (!derived && !exhausted || Global.settings.expert)
                        menu.add(0, 2, 0, R.string.rename)
                    
                    menu.add(0, 11, 0, R.string.move_to)

                    if (exists && (!derived || Global.settings.expert) && !exhausted)
                        menu.add(0, 3, 0, R.string.media_folders)
                    if (!exhausted)
                        menu.add(0, 4, 0, R.string.find_errors)
                    if (exists && !derived && !exhausted) 
                        menu.add(0, 5, 0, R.string.share_tree)
                    if (exists && !derived && !exhausted && Global.settings.expert && Global.settings.trees.size > 1)
                        menu.add(0, 6, 0, R.string.merge_tree)
                    if (exists && !derived && !exhausted && Global.settings.expert && Global.settings.trees.size > 1
                        && tree.shares != null && tree.grade != 0 
                    ) menu.add(0, 7, 0, R.string.compare)
                    if (exists && Global.settings.expert)
                        menu.add(0, 8, 0, R.string.make_backup)
                    if (exists && Global.settings.expert && !exhausted)
                        menu.add(0, 9, 0, R.string.export_gedcom)
                    menu.add(0, 12, 0, R.string.scripts)
                    menu.add(0, 10, 0, R.string.delete)
                    popup.setOnMenuItemClickListener(MenuItemClickListener(position, treeId))
                    popup.show()
                }
                
                return treeView
            }
        }
        
        listView.adapter = adapter
        listView.setOnItemClickListener { parent, _, position, _ ->
            val item = parent.getItemAtPosition(position) as? Map<String, String> ?: return@setOnItemClickListener
            val type = item["type"]
            val title = item["title"]!!
            if (type == "folder") {
                if (title == "📁 ..") {
                    goUpFolder()
                } else {
                    val cleanName = title.removePrefix("📁 ")
                    currentPath = (currentPath ?: "") + cleanName + "/"
                    updateList()
                }
            } else {
                val treeId = item["id"]!!.toInt()
                openTree(treeId)
            }
        }
        
        updateList()

        if (Global.settings.backupUri == BackupViewModel.NO_URI && Global.settings.backup && Global.settings.trees.isNotEmpty()) {
            val bannerView = layoutInflater.inflate(R.layout.banner_layout, listView, false)
            bannerView.findViewById<Button>(R.id.banner_choose).setOnClickListener {
                startActivity(Intent(this, BackupActivity::class.java))
            }
            bannerView.findViewById<Button>(R.id.banner_disable).setOnClickListener {
                Global.settings.backup = false
                Global.settings.save()
                listView.removeHeaderView(bannerView)
            }
            listView.addHeaderView(bannerView)
        }

        bar = Toolbar(this)
        bar.title = getString(R.string.trees)
        bar.inflateMenu(R.menu.trees_menu)
        bar.menu.findItem(R.id.treesMenu_help).setOnMenuItemClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/michelesalvador/FamilyGem/wiki".toUri()))
            return@setOnMenuItemClickListener false
        }
        bar.menu.findItem(R.id.treesMenu_settings).setOnMenuItemClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            return@setOnMenuItemClickListener false
        }
        bar.menu.add(0, 98, 0, R.string.inheritance_settings).setOnMenuItemClickListener {
            app.familyirth.ui.InheritanceUtil.showSettingsDialog(this) {}
            true
        }
        bar.menu.add(0, 99, 0, "Verify Algorithm").setOnMenuItemClickListener {
            lifecycleScope.launch {
                app.familyirth.util.InheritanceVerifier.verifyAll()
                Toast.makeText(this@TreesActivity, "Verification finished. Check Logcat.", Toast.LENGTH_LONG).show()
            }
            true
        }
        listView.addHeaderView(bar)

        findViewById<View>(R.id.fab).setOnClickListener {
            welcome.hide()
            val intent = Intent(this, NewTreeActivity::class.java)
            intent.putExtra(Extra.PATH, currentPath)
            startActivity(intent)
        }

        if ((!birthdayNotifyTapped(intent) && !autoOpenedTree && intent.getBooleanExtra(Extra.AUTO_LOAD_TREE, false))
            && Global.settings.openTree > 0
        ) {
            progress.visibility = View.VISIBLE
            lifecycleScope.launch(IO) {
                if (TreeUtil.openGedcom(Global.settings.openTree, false)) {
                    autoOpenedTree = true
                    startActivity(Intent(this@TreesActivity, MainActivity::class.java))
                } else withContext(Main) { progress.visibility = View.GONE }
            }
        }
    }

    private fun openTree(treeId: Int) {
        val tree = Global.settings.getTree(treeId) ?: return
        val derived = tree.grade == 20
        val exhausted = tree.grade == 30

        if (derived || exhausted) {
            if (!TreeUtil.compareTrees(this@TreesActivity, tree, true)) {
                tree.grade = 10 
                Global.settings.save()
                updateList()
                Toast.makeText(this@TreesActivity, R.string.something_wrong, Toast.LENGTH_LONG).show()
            }
        } else {
            progress.visibility = View.VISIBLE
            if (Global.gc != null && treeId == Global.settings.openTree) { 
                startActivity(Intent(this@TreesActivity, MainActivity::class.java))
                progress.visibility = View.GONE
            } else {
                lifecycleScope.launch(IO) {
                    val success = TreeUtil.openGedcom(treeId, true)
                    withContext(Main) {
                        progress.visibility = View.GONE
                        if (success) {
                            startActivity(Intent(this@TreesActivity, MainActivity::class.java))
                        }
                    }
                }
            }
        }
    }

    private fun showSharedTreeDialog(dateId: String, onCancel: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(R.string.a_new_tree)
            .setMessage(R.string.you_can_download)
            .setNeutralButton(R.string.cancel) { _, _ -> onCancel() }
            .setOnCancelListener { onCancel() }
            .setPositiveButton(R.string.download) { _, _ ->
                progress.visibility = View.VISIBLE
                TreeUtil.launchDownloadSharedTree(lifecycleScope, this, dateId, progress, currentPath, {
                    progress.visibility = View.GONE
                    updateList()
                }, { progress.visibility = View.GONE })
            }.show()
    }

    val zipBackupLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finalizeExport(it, FileType.ZIP_BACKUP)
    }
    val zippedGedcomLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finalizeExport(it, FileType.ZIPPED_GEDCOM)
    }
    val gedcomLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finalizeExport(it, FileType.GEDCOM)
    }

    private fun finalizeExport(result: ActivityResult, fileType: FileType) {
        if (result.resultCode == RESULT_OK) {
            val uri = result.data?.data
            if (uri != null) {
                progress.visibility = View.VISIBLE
                lifecycleScope.launch(IO) {
                    val answer = when (fileType) {
                        FileType.GEDCOM -> exporter.exportGedcom(uri) 
                        FileType.ZIPPED_GEDCOM -> exporter.exportGedcomToZip(uri) 
                        FileType.ZIP_BACKUP -> exporter.exportZipBackup(null, -1, uri) 
                        else -> false
                    }
                    if (answer) Util.toast(exporter.successMessage)
                    else Util.toast(exporter.errorMessage)
                    withContext(Main) { progress.visibility = View.GONE }
                }
            } else Toast.makeText(this, R.string.cant_understand_uri, Toast.LENGTH_LONG).show()
        }
    }

    inner class MenuItemClickListener(val position: Int, val treeId: Int) : PopupMenu.OnMenuItemClickListener {
        override fun onMenuItemClick(item: MenuItem): Boolean {
            val id = item.itemId
            if (id == -1) { 
                GlobalScope.launch(IO) { TreeUtil.saveJson(Global.gc, treeId) }
                Global.shouldSave = false
            } else if (id == 0) { 
                progress.visibility = View.VISIBLE
                lifecycleScope.launch(IO) {
                    if (TreeUtil.openGedcom(treeId, true))
                        startActivity(Intent(this@TreesActivity, MainActivity::class.java))
                    else withContext(Main) { progress.visibility = View.GONE }
                }
            } else if (id == 1) { 
                val intent = Intent(this@TreesActivity, InfoActivity::class.java)
                intent.putExtra(Extra.TREE_ID, treeId)
                startActivity(intent)
            } else if (id == 2) { 
                TreeUtil.renameTree(this@TreesActivity, treeId) { updateList() }
            } else if (id == 3) { 
                startActivity(Intent(this@TreesActivity, MediaFoldersActivity::class.java).putExtra(Extra.TREE_ID, treeId))
            } else if (id == 4) { 
                progress.visibility = View.VISIBLE
                lifecycleScope.launch(Default) {
                    if (findErrors(treeId, false) == null)
                        withContext(Main) { progress.visibility = View.GONE }
                }
            } else if (id == 5) { 
                startActivity(Intent(this@TreesActivity, SharingActivity::class.java).putExtra(Extra.TREE_ID, treeId))
            } else if (id == 6) { 
                startActivity(Intent(this@TreesActivity, MergeActivity::class.java).putExtra(Extra.TREE_ID, treeId))
            } else if (id == 7) { 
                val tree = Global.settings.getTree(treeId)
                if (TreeUtil.compareTrees(this@TreesActivity, tree, false)) {
                    tree.grade = 20
                    tree.backup = false
                    Global.settings.save()
                    updateList()
                } else Toast.makeText(this@TreesActivity, R.string.no_results, Toast.LENGTH_LONG).show()
            } else if (id == 8) { 
                progress.visibility = View.VISIBLE
                lifecycleScope.launch(IO) {
                    exporter.openTree(treeId)
                    FileUtil.openSaf(treeId, FileType.ZIP_BACKUP, zipBackupLauncher)
                }
            } else if (id == 9) { 
                progress.visibility = View.VISIBLE
                lifecycleScope.launch(IO) {
                    if (exporter.openTree(treeId)) {
                        val totMedia = exporter.countMediaFilesToAttach()
                        if (totMedia > 0) {
                            withContext(Main) {
                                val choices = arrayOf(getString(R.string.gedcom_media_zip, totMedia), getString(R.string.gedcom_only))
                                AlertDialog.Builder(this@TreesActivity)
                                    .setTitle(R.string.export_gedcom)
                                    .setSingleChoiceItems(choices, -1) { dialog, selected ->
                                        if (selected == 0) FileUtil.openSaf(treeId, FileType.ZIPPED_GEDCOM, zippedGedcomLauncher)
                                        else FileUtil.openSaf(treeId, FileType.GEDCOM, gedcomLauncher)
                                        dialog.dismiss()
                                    }.show()
                                progress.visibility = View.GONE
                            }
                        } else {
                            FileUtil.openSaf(treeId, FileType.GEDCOM, gedcomLauncher)
                        }
                    } else {
                        Util.toast(exporter.errorMessage)
                        withContext(Main) { progress.visibility = View.GONE }
                    }
                }
            } else if (id == 10) { 
                confirmDelete(this@TreesActivity) {
                    TreeUtil.deleteTree(treeId)
                    updateList()
                }
            } else if (id == 11) {
                showMoveToDialog(treeId)
            } else if (id == 12) {
                showScriptsDialog(treeId)
            } else {
                return false
            }
            return true
        }
    }

    override fun onRestart() {
        super.onRestart()
        findViewById<FrameLayout>(R.id.banner_layout)?.let { banner ->
            if (Global.settings.backupUri != BackupViewModel.NO_URI || !Global.settings.backup) {
                findViewById<ListView>(R.id.trees_list).removeHeaderView(banner)
            }
        }
        updateList()
    }

    private fun goUpFolder() {
        if (currentPath == null) return
        val parts = currentPath!!.trim('/').split("/")
        currentPath = if (parts.size <= 1) {
            null
        } else {
            parts.dropLast(1).joinToString("/", postfix = "/")
        }
        updateList()
    }

    private fun renameFolder(folderPath: String, oldName: String) {
        val input = EditText(this)
        input.setText(oldName)
        input.setPadding(50, 20, 50, 20)
        val container = FrameLayout(this)
        container.addView(input)

        AlertDialog.Builder(this)
            .setTitle(R.string.rename_folder)
            .setView(container)
            .setPositiveButton(R.string.save) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty() && newName != oldName) {
                    val newFolderPath = folderPath.removeSuffix("$oldName/") + newName + "/"
                    Global.settings.trees.forEach { tree ->
                        if (tree.path != null && tree.path.startsWith(folderPath)) {
                            tree.path = tree.path.replaceFirst(folderPath, newFolderPath)
                        }
                    }
                    Global.settings.save()
                    updateList()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun moveFolder(folderPath: String, folderName: String) {
        val allPaths = mutableSetOf<String>()
        allPaths.add("/")
        Global.settings.trees.forEach {
            val p = it.path
            if (p != null && p.isNotEmpty()) {
                val parts = p.trim('/').split("/")
                var accumulated = ""
                parts.forEach { part ->
                    accumulated += "$part/"
                    allPaths.add(accumulated)
                }
            }
        }
        // Exclude current folder and its subfolders from destination
        val possiblePaths = allPaths.filter { !it.startsWith(folderPath) }.sorted()
        val choices = possiblePaths.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(R.string.move_folder_to)
            .setItems(choices) { _, which ->
                val targetParentPath = choices[which]
                val newFolderPath = if (targetParentPath == "/") "$folderName/" else "$targetParentPath$folderName/"
                
                Global.settings.trees.forEach { tree ->
                    if (tree.path != null && tree.path.startsWith(folderPath)) {
                        tree.path = tree.path.replaceFirst(folderPath, newFolderPath)
                    }
                }
                Global.settings.save()
                updateList()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun deleteFolder(folderPath: String) {
        confirmDelete(this) {
            val treesToDelete = Global.settings.trees.filter { it.path != null && it.path.startsWith(folderPath) }
            treesToDelete.forEach { tree ->
                TreeUtil.deleteTree(tree.id)
            }
            updateList()
        }
    }

    private fun showMoveToDialog(treeId: Int) {
        val tree = Global.settings.getTree(treeId) ?: return
        val allPaths = mutableSetOf<String>()
        allPaths.add("/") 
        Global.settings.trees.forEach { 
            val p = it.path
            if (p != null && p.isNotEmpty()) {
                val parts = p.trim('/').split("/")
                var accumulated = ""
                parts.forEach { part ->
                    accumulated += "$part/"
                    allPaths.add(accumulated)
                }
            }
        }
        val sortedPaths = allPaths.toList().sorted()
        val choices = sortedPaths.toTypedArray()
        
        AlertDialog.Builder(this)
            .setTitle(R.string.move_to)
            .setItems(choices) { _, which ->
                val chosen = choices[which]
                tree.path = if (chosen == "/") null else chosen
                Global.settings.save()
                updateList()
            }
            .setNeutralButton("New folder") { _, _ ->
                showNewFolderDialog(tree)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showScriptsDialog(treeId: Int) {
        GedcomScripts.showScriptsDialog(this, treeId) {
            updateList()
        }
    }

    private fun showNewFolderDialog(tree: Settings.Tree) {
        val input = EditText(this)
        input.hint = "Folder name"
        input.setPadding(50, 20, 50, 20)
        val container = FrameLayout(this)
        container.addView(input)

        AlertDialog.Builder(this)
            .setTitle("New folder")
            .setView(container)
            .setPositiveButton(R.string.create) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    tree.path = (currentPath ?: "") + name + "/"
                    Global.settings.save()
                    updateList()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("autoOpenedTree", autoOpenedTree)
        outState.putString("currentPath", currentPath)
    }

    override fun onStop() {
        super.onStop()
        progress.visibility = View.GONE
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        birthdayNotifyTapped(intent)
    }

    private fun birthdayNotifyTapped(intent: Intent): Boolean {
        val treeId = intent.getIntExtra(Notifier.TREE_ID_KEY, 0)
        if (treeId > 0) {
            progress.visibility = View.VISIBLE
            lifecycleScope.launch(IO) {
                if (TreeUtil.openGedcom(treeId, true)) {
                    Global.indi = intent.getStringExtra(Notifier.PERSON_ID_KEY)
                    startActivity(Intent(this@TreesActivity, MainActivity::class.java))
                    Notifier(this@TreesActivity, Global.gc, treeId, Notifier.What.DEFAULT) 
                } else withContext(Main) { progress.visibility = View.GONE }
            }
            return true
        }
        return false
    }

    private fun retrieveReferrer() {
        val client = InstallReferrerClient.newBuilder(this).build()
        client.startConnection(object : InstallReferrerStateListener {
            override fun onInstallReferrerSetupFinished(answer: Int) {
                when (answer) {
                    InstallReferrerClient.InstallReferrerResponse.OK -> try {
                        val details = client.installReferrer
                        val referrer = details.installReferrer
                        if (referrer != null && referrer.matches("\\d{14}".toRegex())) { 
                            Global.settings.referrer = referrer
                            showSharedTreeDialog(referrer, welcome::show)
                        } else { 
                            Global.settings.referrer = null 
                            welcome.show()
                        }
                        Global.settings.save()
                        client.endConnection()
                    } catch (e: Exception) {
                        U.toast(e.localizedMessage)
                    }
                    InstallReferrerClient.InstallReferrerResponse.FEATURE_NOT_SUPPORTED, 
                    InstallReferrerClient.InstallReferrerResponse.SERVICE_UNAVAILABLE -> { 
                        Global.settings.referrer = null 
                        Global.settings.save()
                        welcome.show()
                    }
                }
            }

            override fun onInstallReferrerServiceDisconnected() {
                U.toast("Install Referrer Service Disconnected")
            }
        })
    }

    fun updateList() {
        Log.d("TreesActivity", "updateList: currentPath=$currentPath")
        treeList.clear()
        
        if (currentPath != null) {
            val item = HashMap<String, String>()
            item["id"] = "-1"
            item["title"] = "📁 .."
            item["data"] = "Parent folder"
            item["type"] = "folder"
            treeList.add(item)
        }

        val folders = mutableSetOf<String>()
        val currentTrees = mutableListOf<Settings.Tree>()

        for (tree in Global.settings.trees) {
            val treePath = tree.path
            if (currentPath == null) {
                if (treePath == null || treePath.isEmpty()) {
                    currentTrees.add(tree)
                } else {
                    val rootFolder = treePath.split("/")[0]
                    folders.add(rootFolder)
                }
            } else {
                if (treePath != null && treePath.startsWith(currentPath!!)) {
                    val subPath = treePath.substring(currentPath!!.length)
                    if (subPath.isEmpty()) {
                        currentTrees.add(tree)
                    } else {
                        val subFolder = subPath.split("/")[0]
                        folders.add(subFolder)
                    }
                }
            }
        }

        for (folder in folders.sorted()) {
            val item = HashMap<String, String>()
            item["id"] = "-2"
            item["title"] = "📁 $folder"
            item["data"] = "Folder"
            item["type"] = "folder"
            treeList.add(item)
        }

        for (tree in currentTrees) {
            val item: MutableMap<String, String> = HashMap(4)
            item["id"] = tree.id.toString()
            item["title"] = tree.title
            if (Global.gc != null && Global.settings.openTree == tree.id)
                TreeUtil.refreshData(Global.gc, tree)
            item["data"] = tree.getBasicData()
            item["type"] = "tree"
            treeList.add(item)
        }
        adapter.notifyDataSetChanged()
    }

    private var errorList: LinkedHashMap<String, Int> = LinkedHashMap()

    suspend fun findErrors(treeId: Int, correct: Boolean): Gedcom? {
        errorList.clear()
        val gedcom = if (Global.shouldSave && treeId == Global.settings.openTree && Global.gc != null) Global.gc
        else TreeUtil.readJson(treeId) ?: return null

        val tree = Global.settings.getTree(treeId)
        val root = gedcom.getPerson(tree.root)
        if (tree.root != null && root == null) {
            if (gedcom.people.isNotEmpty()) {
                if (correct) {
                    tree.root = TreeUtil.findRootId(gedcom)
                    Global.settings.save()
                } else addError("Missing root person")
            } else { 
                if (correct) {
                    tree.root = null
                    Global.settings.save()
                } else addError("Root without people")
            }
        }
        if (root == null && gedcom.people.isNotEmpty()) {
            if (correct) {
                tree.root = TreeUtil.findRootId(gedcom)
                Global.settings.save()
            } else addError("Root not defined")
        }
        val shareRoot = gedcom.getPerson(tree.shareRoot)
        if (tree.shareRoot != null && shareRoot == null) {
            if (correct) {
                tree.shareRoot = null 
                Global.settings.save()
            } else addError("Missing share root person")
        }

        gedcom.people.filter { it.id == null }.forEach {
            if (correct) it.id = U.newID(gedcom, Person::class.java)
            else addError("INDI without ID")
        }
        gedcom.families.filter { it.id == null }.forEach {
            if (correct) it.id = U.newID(gedcom, Family::class.java)
            else addError("FAM without ID")
        }
        gedcom.media.filter { it.id == null }.forEach {
            if (correct) it.id = U.newID(gedcom, Media::class.java)
            else addError("OBJE without ID")
        }
        gedcom.notes.filter { it.id == null }.forEach {
            if (correct) it.id = U.newID(gedcom, Note::class.java)
            else addError("NOTE without ID")
        }
        gedcom.sources.filter { it.id == null }.forEach {
            if (correct) it.id = U.newID(gedcom, Source::class.java)
            else addError("SOUR without ID")
        }
        gedcom.repositories.filter { it.id == null }.forEach {
            if (correct) it.id = U.newID(gedcom, Repository::class.java)
            else addError("REPO without ID")
        }
        gedcom.submitters.filter { it.id == null }.forEach {
            if (correct) it.id = U.newID(gedcom, Submitter::class.java)
            else addError("SUBM without ID")
        }

        val doneIds: MutableSet<String> = mutableSetOf()
        gedcom.people.filterNot { it.id == null }.filter { person -> gedcom.people.count { it.id == person.id } > 1 }
            .filterNot { doneIds.add(it.id) }.forEach {
                if (correct) it.id = U.newID(gedcom, Person::class.java)
                else addError("Multiple INDI with ID ${it.id}")
            }
        doneIds.clear()
        gedcom.families.filterNot { it.id == null }.filter { family -> gedcom.families.count { it.id == family.id } > 1 }
            .filterNot { doneIds.add(it.id) }.forEach {
                if (correct) it.id = U.newID(gedcom, Family::class.java)
                else addError("Multiple FAM with ID ${it.id}")
            }
        doneIds.clear()
        gedcom.media.filterNot { it.id == null }.filter { media -> gedcom.media.count { it.id == media.id } > 1 }
            .filterNot { doneIds.add(it.id) }.forEach {
                if (correct) it.id = U.newID(gedcom, Media::class.java)
                else addError("Multiple OBJE with ID ${it.id}")
            }
        doneIds.clear()
        gedcom.notes.filterNot { it.id == null }.filter { note -> gedcom.notes.count { it.id == note.id } > 1 }
            .filterNot { doneIds.add(it.id) }.forEach {
                if (correct) it.id = U.newID(gedcom, Note::class.java)
                else addError("Multiple NOTE with ID ${it.id}")
            }
        doneIds.clear()
        gedcom.sources.filterNot { it.id == null }.filter { source -> gedcom.sources.count { it.id == source.id } > 1 }
            .filterNot { doneIds.add(it.id) }.forEach {
                if (correct) it.id = U.newID(gedcom, Source::class.java)
                else addError("Multiple SOUR with ID ${it.id}")
            }
        doneIds.clear()
        gedcom.repositories.filterNot { it.id == null }.filter { repo -> gedcom.repositories.count { it.id == repo.id } > 1 }
            .filterNot { doneIds.add(it.id) }.forEach {
                if (correct) it.id = U.newID(gedcom, Repository::class.java)
                else addError("Multiple REPO with ID ${it.id}")
            }
        doneIds.clear()
        gedcom.submitters.filterNot { it.id == null }.filter { submitter -> gedcom.submitters.count { it.id == submitter.id } > 1 }
            .filterNot { doneIds.add(it.id) }.forEach {
                if (correct) it.id = U.newID(gedcom, Submitter::class.java)
                else addError("Multiple SUBM with ID ${it.id}")
            }

        if (correct) gedcom.createIndexes()

        val familyIterator = gedcom.families.iterator()
        while (familyIterator.hasNext()) {
            val family = familyIterator.next()
            if (family.eventsFacts.isEmpty() && family.notes.isEmpty() && family.noteRefs.isEmpty() && family.media.isEmpty()
                && family.mediaRefs.isEmpty() && family.sourceCitations.isEmpty() && family.extensions.isEmpty()
            ) {
                val members = family.husbandRefs.size + family.wifeRefs.size + family.childRefs.size
                if (members <= 1) {
                    if (correct) familyIterator.remove()
                    else addError(if (members == 0) "${family.id} is empty family" else "${family.id} is single-member family")
                }
            }
        }
        if (gedcom.families.isEmpty() && correct) gedcom.families = null

        gedcom.people.forEach { person ->
            val personId = person.id
            val pfrIterator = person.parentFamilyRefs.iterator()
            while (pfrIterator.hasNext()) {
                val familyId = pfrIterator.next().ref
                if (familyId == null) {
                    if (correct) pfrIterator.remove()
                    else addError("FAMC without value in $personId")
                } else if (gedcom.families.none { it.id == familyId }) {
                    if (correct) pfrIterator.remove()
                    else addError("Broken FAMC $familyId in $personId")
                } else {
                    val family = gedcom.getFamily(familyId)
                    if (family.childRefs.none { it.ref == person.id }) {
                        if (correct) {
                            val childRef = ChildRef()
                            childRef.ref = person.id
                            family.addChild(childRef)
                        } else addError("Missing CHIL $personId in $familyId")
                    }
                    if (person.parentFamilyRefs.filter { it.ref == familyId }.size > 1) {
                        if (correct) pfrIterator.remove()
                        else addError("Multiple FAMC $familyId in $personId")
                    }
                }
            }
            if (person.parentFamilyRefs.isEmpty() && correct) {
                person.parentFamilyRefs = null
            }
            val sfrIterator = person.spouseFamilyRefs.iterator()
            while (sfrIterator.hasNext()) {
                val familyId = sfrIterator.next().ref
                if (familyId == null) {
                    if (correct) sfrIterator.remove()
                    else addError("FAMS without value in $personId")
                } else if (gedcom.families.none { it.id == familyId }) {
                    if (correct) sfrIterator.remove()
                    else addError("Broken FAMS $familyId in $personId")
                } else {
                    val family = gedcom.getFamily(familyId)
                    if (family.husbandRefs.none { it.ref == person.id } && family.wifeRefs.none { it.ref == person.id }) {
                        val female = person.sex.isFemale()
                        if (correct) {
                            val spouseRef = SpouseRef()
                            spouseRef.ref = person.id
                            if (female) family.addWife(spouseRef) else family.addHusband(spouseRef)
                        } else addError(if (female) "Missing WIFE $personId in $familyId" else "Missing HUSB $personId in $familyId")
                    }
                    if (person.spouseFamilyRefs.filter { it.ref == familyId }.size > 1) {
                        if (correct) sfrIterator.remove()
                        else addError("Multiple FAMS $familyId in $personId")
                    }
                }
            }
            if (person.spouseFamilyRefs.isEmpty() && correct) {
                person.spouseFamilyRefs = null
            }

            val mediaIterator = person.mediaRefs.iterator()
            while (mediaIterator.hasNext()) {
                val mediaId = mediaIterator.next().ref
                val media = gedcom.getMedia(mediaId)
                if (media == null) {
                    if (correct) mediaIterator.remove()
                    else addError("Broken OBJE $mediaId in $personId")
                } else if (person.mediaRefs.filter { it.ref == mediaId }.size > 1) {
                    if (correct) mediaIterator.remove()
                    else addError("Multiple OBJE $mediaId in $personId")
                }
            }
        }
        gedcom.families.forEach { family ->
            val familyId = family.id
            val husbandIterator = family.husbandRefs.iterator()
            while (husbandIterator.hasNext()) {
                val husbandId = husbandIterator.next().ref
                if (husbandId == null) {
                    if (correct) husbandIterator.remove()
                    else addError("HUSB without value in $familyId")
                } else if (gedcom.people.none { it.id == husbandId }) {
                    if (correct) husbandIterator.remove()
                    else addError("Broken HUSB $husbandId in $familyId")
                } else {
                    val husband = gedcom.getPerson(husbandId)
                    if (husband.spouseFamilyRefs.none { it.ref == familyId }) {
                        if (correct) {
                            val newSpouse = SpouseFamilyRef()
                            newSpouse.ref = familyId
                            husband.addSpouseFamilyRef(newSpouse)
                        } else addError("Missing FAMS $familyId in ${husband.id}")
                    }
                    if (family.husbandRefs.filter { it.ref == husbandId }.size > 1) {
                        if (correct) husbandIterator.remove()
                        else addError("Multiple HUSB $husbandId in $familyId")
                    }
                }
            }
            if (family.husbandRefs.isEmpty() && correct) {
                family.husbandRefs = null
            }
            val wifeIterator = family.wifeRefs.iterator()
            while (wifeIterator.hasNext()) {
                val wifeId = wifeIterator.next().ref
                if (wifeId == null) {
                    if (correct) wifeIterator.remove()
                    else addError("WIFE without value in $familyId")
                } else if (gedcom.people.none { it.id == wifeId }) {
                    if (correct) wifeIterator.remove()
                    else addError("Broken WIFE $wifeId in $familyId")
                } else {
                    val wife = gedcom.getPerson(wifeId)
                    if (wife.spouseFamilyRefs.none { it.ref == familyId }) {
                        if (correct) {
                            val spouseFamilyRef = SpouseFamilyRef()
                            spouseFamilyRef.ref = familyId
                            wife.addSpouseFamilyRef(spouseFamilyRef)
                        } else addError("Missing FAMS $familyId in $wifeId")
                    }
                    if (family.wifeRefs.filter { it.ref == wifeId }.size > 1) {
                        if (correct) wifeIterator.remove()
                        else addError("Multiple WIFE $wifeId in $familyId")
                    }
                }
            }
            if (family.wifeRefs.isEmpty() && correct) {
                family.wifeRefs = null
            }
            val errors = FamilyUtil.updateSpouseRoles(family, gedcom, correct)
            if (!correct) errors.forEach { addError(it) }
            val childIterator = family.childRefs.iterator()
            while (childIterator.hasNext()) {
                val childId = childIterator.next().ref
                if (childId == null) {
                    if (correct) childIterator.remove()
                    else addError("CHIL without value in $familyId")
                } else if (gedcom.people.none { it.id == childId }) {
                    if (correct) childIterator.remove()
                    else addError("Broken CHIL $childId in $familyId")
                } else {
                    val child = gedcom.getPerson(childId)
                    if (child.parentFamilyRefs.none { it.ref == familyId }) {
                        if (correct) {
                            val parentFamilyRef = ParentFamilyRef()
                            parentFamilyRef.ref = familyId
                            child.addParentFamilyRef(parentFamilyRef)
                        } else addError("Missing FAMC $familyId in $childId")
                    }
                    if (family.childRefs.filter { it.ref == childId }.size > 1) {
                        if (correct) childIterator.remove()
                        else addError("Multiple CHIL $childId in $familyId")
                    }
                }
            }
            if (family.childRefs.isEmpty() && correct) {
                family.childRefs = null
            }
        }

        gedcom.people.forEach { person ->
            person.names.forEach {
                if (it.type != null && it.typeTag == null) {
                    if (correct) it.typeTag = "TYPE"
                    else addError("NAME without TYPE tag in ${person.id}")
                }
            }
        }

        val mediaList = MediaList(gedcom)
        gedcom.accept(mediaList)
        mediaList.list.forEach {
            if (it.fileTag == null) {
                if (correct) it.fileTag = "FILE"
                else addError("OBJE without FILE tag")
            }
        }

        if (!correct) {
            val dialog = AlertDialog.Builder(this)
            val total = errorList.values.sum()
            var message: String
            if (total == 0) message = getString(R.string.all_ok)
            else {
                message = if (total == 1) getString(R.string.error_found) else getString(R.string.errors_found, total)
                message += "\n"
                errorList.forEach {
                    message += it.key
                    message += if (it.value > 1) " (×${it.value})\n" else "\n"
                }
            }
            dialog.setMessage(message)
            if (total > 0) {
                dialog.setPositiveButton(R.string.correct) { _, _ ->
                    progress.visibility = View.VISIBLE
                    lifecycleScope.launch(Default) {
                        val correctGedcom = findErrors(treeId, true)
                        if (correctGedcom != null) {
                            TreeUtil.saveJson(correctGedcom, treeId)
                            Global.shouldSave = false 
                            if (treeId == Global.settings.openTree && Global.gc != null) Global.gc = correctGedcom
                            else Global.gc = null 
                            findErrors(treeId, false)
                            withContext(Main) { updateList() }
                        }
                    }
                }
            }
            dialog.setNeutralButton(R.string.cancel, null)
            withContext(Main) {
                progress.visibility = View.GONE
                dialog.show()
            }
        }
        return gedcom
    }

    private fun addError(description: String) {
        if (!errorList.contains(description)) errorList[description] = 1
        else errorList[description] = errorList[description]!! + 1
    }
}
