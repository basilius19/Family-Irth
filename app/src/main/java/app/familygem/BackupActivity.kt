package app.familygem

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat.getColor
import androidx.core.content.ContextCompat.getDrawable
import androidx.core.graphics.Insets
import androidx.core.net.toUri
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.viewpager2.adapter.FragmentStateAdapter
import app.familygem.BackupViewModel.Companion.NO_URI
import app.familygem.databinding.BackupActivityBinding
import app.familygem.databinding.BackupRecoverFragmentBinding
import app.familygem.databinding.BackupSaveFragmentBinding
import app.familygem.util.InsetsUtil
import app.familygem.util.TreeUtil
import app.familygem.util.Util
import com.google.android.material.tabs.TabLayoutMediator
import kotlinx.coroutines.launch
import java.util.Date

/** Local backup manager for all trees. */
class BackupActivity : AppCompatActivity() {

        lateinit var binding: BackupActivityBinding
    private val viewModel = Global.backupViewModel
    var insets = Insets.NONE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = BackupActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
        InsetsUtil(binding.root) {
            binding.backupLayout.updatePadding(left = it.left, top = it.top, right = it.right)
            this@BackupActivity.insets = it
        }

        with(binding) {
            // Toolbar
            backupToolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
            backupToolbar.inflateMenu(R.menu.switcher)
            val item = backupToolbar.menu.findItem(R.id.switch_item)
            item.setActionView(R.layout.switch_layout)
            val switch = item.actionView!!.findViewById<SwitchCompat>(R.id.switch_widget)
            switch.isChecked = Global.settings.backup
            switch.setOnCheckedChangeListener { _, isChecked ->
                Global.settings.backup = isChecked
                Global.settings.save()
                backupContainer.isVisible = isChecked
            }
            if (!Global.settings.backup) {
                backupContainer.isVisible = false
                viewModel.working(false)
            }
            // Backup folder
            viewModel.displayFolder()
            val backupFolderLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    val uri = result.data?.data
                    if (uri != null) {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                        viewModel.setFolder(uri)
                    }
                }
            }
            val pickFolder = View.OnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val initialUri = if (Global.settings.backupUri != NO_URI) Global.settings.backupUri.toUri() else Uri.EMPTY
                    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
                }
                backupFolderLauncher.launch(intent)
            }
            viewModel.mainState.observe(this@BackupActivity) {
                when (it) {
                    is MainState.Success -> {
                        backupTitle.isVisible = true
                        backupTitle.setOnClickListener(pickFolder)
                        backupText.isVisible = true
                        backupText.text = if (Global.settings.expert) Uri.decode(it.uri.toString()) else it.uri.lastPathSegment
                        backupText.setOnClickListener(pickFolder)
                        backupButton.isVisible = false
                    }
                    is MainState.Error -> {
                        if (it.exception is InvalidUriException) {
                            backupTitle.isVisible = false
                            backupText.isVisible = false
                            backupButton.isVisible = true
                            backupButton.setOnClickListener(pickFolder)
                        } else {
                            backupTitle.isVisible = true
                            backupTitle.setOnClickListener(pickFolder)
                            backupText.isVisible = true
                            backupText.text = it.exception.localizedMessage
                            backupText.setOnClickListener(pickFolder)
                            backupButton.isVisible = false
                        }
                    }
                }
                viewModel.updateState()
            }
            viewModel.loading.observe(this@BackupActivity) {
                backupProgress.isVisible = it
            }
            backupPager.adapter = PagesAdapter(this@BackupActivity)
            TabLayoutMediator(backupTabs, backupPager) { tab, position ->
                tab.text = getString(if (position == 0) R.string.save else R.string.recover)
            }.attach()
            viewModel.getBackupFolder() // To update backup button state
        }
    }

    class PagesAdapter(activity: FragmentActivity) : FragmentStateAdapter(activity) {
        override fun createFragment(position: Int): Fragment {
            return if (position == 0) SaveFragment() else RecoverFragment()
        }

        override fun getItemCount() = 2
    }

    class SaveFragment : Fragment() {
        private val viewModel = Global.backupViewModel
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
            val binding = BackupSaveFragmentBinding.inflate(inflater, container, false)
            viewModel.listActualTrees()
            viewModel.saveState.observe(viewLifecycleOwner) { state ->
                when (state) {
                    SaveState.Success -> {
                        binding.backupSaveBox.removeAllViews()
                        viewModel.treeItems.forEach { item ->
                            val treeView = inflater.inflate(R.layout.backup_tree_item, binding.backupSaveBox, false)
                            binding.backupSaveBox.addView(treeView)
                            val idView = treeView.findViewById<TextView>(R.id.backupTree_id)
                            if (Global.settings.expert) idView.text = item.tree.id.toString()
                            else idView.isVisible = false
                            treeView.findViewById<TextView>(R.id.backupTree_title).text = item.tree.title
                            val detailView = treeView.findViewById<TextView>(R.id.backupTree_detail)
                            detailView.text = item.detail
                            if (item.backupDone == true)
                                detailView.setTextColor(getColor(requireContext(), R.color.text))
                            else if (item.backupDone == false)
                                detailView.setTextColor(getColor(requireContext(), android.R.color.holo_red_dark))
                            val checkbox = treeView.findViewById<CheckBox>(R.id.backupTree_checkbox)
                            checkbox.isChecked = item.tree.backup
                            checkbox.setOnClickListener {
                                viewModel.selectTree(item)
                            }
                            treeView.setOnClickListener {
                                viewModel.selectTree(item)
                                checkbox.isChecked = item.tree.backup
                            }
                        }
                        viewModel.working(false)
                    }
                    is SaveState.Error -> {
                        binding.backupSaveBox.removeAllViews()
                        val view = TextView(requireContext())
                        view.text = state.message
                        view.setPadding(U.dpToPx(16F))
                        view.gravity = Gravity.CENTER_HORIZONTAL
                        binding.backupSaveBox.addView(view)
                        viewModel.working(false)
                    }
                    SaveState.Saving -> {
                        viewModel.working(true)
                        viewModel.backupSelectedTrees()
                    }
                }
                viewModel.updateState()
            }
            // Backup button
            viewModel.canBackup.observe(viewLifecycleOwner) {
                binding.backupSaveButton.isEnabled = it
            }
            binding.backupSaveButton.setOnClickListener {
                viewModel.saveState.value = SaveState.Saving
            }
            val bottomInset = (activity as? BackupActivity)?.insets?.bottom ?: 0
            binding.backupSaveLayout.updatePadding(bottom = bottomInset + U.dpToPx(30F))
            return binding.root
        }
    }

    /** List of recoverable backup files. */
    class RecoverFragment : Fragment() {
        private val viewModel = Global.backupViewModel
        private var _binding: BackupRecoverFragmentBinding? = null
        private val binding get() = _binding!!

        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
            _binding = BackupRecoverFragmentBinding.inflate(inflater, container, false)
            val boxView = binding.backupRecoverBox
            viewLifecycleOwner.lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    viewModel.recoverState.collect { state ->
                        when (state) {
                            RecoverState.Loading -> {
                                viewModel.working(true)
                                viewModel.loadBackupFiles()
                            }
                            is RecoverState.Success -> {
                                displayBackupItems(state.items)
                            }
                            is RecoverState.Error -> {
                                displayMessage(boxView, state.message ?: getString(R.string.something_wrong))
                            }
                            is RecoverState.Notice -> {
                                displayMessage(boxView, state.message)
                            }
                        }
                        viewModel.updateState()
                    }
                }
            }
            binding.backupRecoverSwipe.setOnRefreshListener {
                viewModel.recoverState.value = RecoverState.Loading
                binding.backupRecoverSwipe.isRefreshing = false
            }
            viewModel.recoverState.value = RecoverState.Loading
            val bottomInset = (activity as? BackupActivity)?.insets?.bottom ?: 0
            binding.backupRecoverBox.updatePadding(bottom = bottomInset)
            return binding.root
        }

        override fun onDestroyView() {
            super.onDestroyView()
            _binding = null
        }

        /** Makes a message appear in the layout. */
        private fun displayMessage(layout: LinearLayout, message: String) {
            layout.removeAllViews()
            val textView = TextView(requireContext())
            textView.text = message
            textView.setPadding(U.dpToPx(16F))
            textView.gravity = Gravity.CENTER
            layout.addView(textView)
            viewModel.working(isWorking = false)
        }

        private fun displayBackupItems(items: List<BackupItem>) {
            val boxView = binding.backupRecoverBox
            boxView.removeAllViews()
            items.forEach { item ->
                val file = item.documentFile
                val backupView = layoutInflater.inflate(R.layout.backup_file_item, boxView, false)
                boxView.addView(backupView)
                val nameView = backupView.findViewById<TextView>(R.id.backup_fileName)
                nameView.text = file.name
                val labelView = backupView.findViewById<TextView>(R.id.backup_label)
                labelView.text = item.label
                backupView.findViewById<TextView>(R.id.backup_date).text = DateUtils.getRelativeTimeSpanString(
                    file.lastModified(), Date().time, DateUtils.SECOND_IN_MILLIS,
                ).toString()
                backupView.findViewById<TextView>(R.id.backup_size).text = Formatter.formatFileSize(context, file.length())
                // Detail view
                val detailView = backupView.findViewById<LinearLayout>(R.id.backup_detail)
                val deleteButton = detailView.findViewById<Button>(R.id.backup_delete)
                deleteButton.setOnClickListener {
                    Util.confirmDelete(requireContext()) {
                        viewModel.deleteBackupFile(item)
                    }
                }
                val recoverButton = detailView.findViewById<Button>(R.id.backup_recover)
                when (item.valid) {
                    null -> { // Initial state
                        labelView.setTextColor(getColor(requireContext(), R.color.accent))
                        recoverButton.isVisible = false
                    }
                    true -> { // Valid backup
                        recoverButton.setOnClickListener { button ->
                            button.isEnabled = false
                            viewModel.working(true)
                            (activity as? BackupActivity)?.binding?.backupProgress?.let { progressView ->
                                TreeUtil.launchUnzipTree(lifecycleScope, requireContext(), null, file.uri, progressView, null, {
                                    button.isEnabled = true
                                    viewModel.listActualTrees()
                                }) { viewModel.working(false) }
                            }
                        }
                    }
                    else -> { // Invalid backup
                        labelView.setTextColor(getColor(requireContext(), R.color.gray_text))
                        recoverButton.isVisible = false
                        backupView.findViewById<RelativeLayout>(R.id.backup_text).alpha = 0.7F
                    }
                }
                detailView.isVisible = false
                // Shows or hides detail
                backupView.setOnClickListener {
                    boxView.children.filterNot { it == backupView }.forEach {
                        it.findViewById<LinearLayout>(R.id.backup_detail).isVisible = false
                        it.background = null
                    }
                    detailView.isVisible = !detailView.isVisible
                    backupView.background = if (detailView.isVisible) {
                        getDrawable(requireContext(), R.drawable.generic_background)
                    } else {
                        null
                    }
                }
            }
        }
    }
}
