package app.familygem.main

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.Insets
import androidx.core.view.GravityCompat
import androidx.core.view.MenuProvider
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.FragmentManager
import app.familygem.Global
import app.familygem.R
import app.familygem.U
import app.familygem.constant.Choice
import app.familygem.constant.Extra
import app.familygem.constant.Image
import app.familygem.databinding.MainActivityBinding
import app.familygem.detail.MediaActivity
import app.familygem.util.FileUtil.showImage
import app.familygem.util.GedcomScripts
import app.familygem.util.InsetsUtil
import app.familygem.util.TreeUtil
import app.familygem.visitor.FindStack
import app.familygem.visitor.MediaList
import app.familygem.visitor.NoteList
import com.google.android.material.navigation.NavigationView

class MainActivity : AppCompatActivity(), NavigationView.OnNavigationItemSelectedListener {

    lateinit var binding: MainActivityBinding
    lateinit var manager: FragmentManager
    private var _frontFragment: BaseFragment? = null
    val frontFragment: BaseFragment
        get() = _frontFragment!!
    var lastInsets: Insets? = null

    private val menuIds: List<Int> = listOf(
        R.id.menu_diagram, R.id.menu_persons, R.id.menu_families, R.id.menu_media, R.id.menu_notes,
        R.id.menu_sources, R.id.menu_repositories, R.id.menu_submitters, R.id.menu_settings
    )
    private val fragments = listOf<Class<*>>(
        DiagramFragment::class.java, PersonsFragment::class.java, FamiliesFragment::class.java,
        GalleryFragment::class.java, NotesFragment::class.java, SourcesFragment::class.java, RepositoriesFragment::class.java,
        SubmittersFragment::class.java, TreeSettingsFragment::class.java
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        binding = MainActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.mainToolbar)
        manager = supportFragmentManager

        InsetsUtil(binding.root) { insets ->
            lastInsets = insets
            binding.mainToolbar.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = insets.top
            }
            _frontFragment?.interfacer?.invoke(insets)
        }

        val toggle = ActionBarDrawerToggle(this, binding.mainLayout, binding.mainToolbar, R.string.drawer_open, R.string.drawer_close)
        binding.mainLayout.addDrawerListener(toggle)
        toggle.syncState()
        binding.mainMenu.setNavigationItemSelectedListener(this)

        addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
                post {
                    menu.clear()
                    if (Global.gc != null) {
                        supportActionBar?.let {
                            frontFragment.updateToolbar(it, menu, inflater)
                        }
                    }
                }
            }

            override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                if (menuItem.itemId == R.id.menu_inheritance_settings) {
                    app.familyirth.ui.InheritanceUtil.showSettingsDialog(this@MainActivity) {
                        refreshInterface()
                    }
                    return true
                }
                frontFragment.selectItem(menuItem.itemId)
                return true
            }
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.mainLayout.isDrawerOpen(GravityCompat.START)) {
                    binding.mainLayout.closeDrawer(GravityCompat.START)
                } else {
                    if (frontFragment is DiagramFragment) {
                        finish()
                    } else {
                        if (manager.backStackEntryCount > 1) {
                            manager.popBackStack()
                        } else {
                            finish()
                        }
                    }
                }
            }
        })

        if (savedInstanceState == null) {
            if (intent.getBooleanExtra(Choice.PERSON, false)) {
                showFragment(PersonsFragment())
            } else {
                showFragment(DiagramFragment())
            }
        }
    }

    override fun onNavigationItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.menu_inheritance_settings) {
            app.familyirth.ui.InheritanceUtil.showSettingsDialog(this) {
                refreshInterface()
            }
        } else if (item.itemId == R.id.menu_diagram && isCurrentFragment(DiagramFragment::class.java)) {
            Global.indi = Global.settings.currentTree.root
            val openDiagram = Runnable { U.whichParentsToShow(this, Global.gc.getPerson(Global.indi), 1) }
            if (TreeUtil.isGlobalGedcomOk(openDiagram)) openDiagram.run()
        } else {
            val index = menuIds.indexOf(item.itemId)
            if (index != -1) {
                val fragmentClass = fragments[index]
                val existingFragment = manager.findFragmentByTag(fragmentClass.simpleName) as BaseFragment?
                if (existingFragment != null) {
                    manager.beginTransaction().remove(existingFragment).commit()
                    showFragment(existingFragment)
                } else {
                    val fragment = fragmentClass.getDeclaredConstructor().newInstance() as BaseFragment
                    showFragment(fragment)
                }
            }
        }
        binding.mainLayout.closeDrawer(GravityCompat.START)
        return true
    }

    private fun isCurrentFragment(fragmentClass: Class<*>): Boolean {
        return frontFragment.javaClass == fragmentClass
    }

    fun showFragment(fragment: BaseFragment) {
        manager.beginTransaction()
            .replace(R.id.main_fragment, fragment, fragment.javaClass.simpleName)
            .addToBackStack(null)
            .commit()
        _frontFragment = fragment
        binding.mainToolbar.visibility = if (fragment is DiagramFragment) View.GONE else View.VISIBLE
        lastInsets?.let { fragment.interfacer?.invoke(it) }
        post {
            refreshToolbar()
            selectMenuItem()
        }
    }

    private fun selectMenuItem() {
        val index = fragments.indexOf(frontFragment.javaClass)
        if (index != -1) {
            binding.mainMenu.setCheckedItem(menuIds[index])
        }
    }

    private fun refreshToolbar() {
        invalidateOptionsMenu()
    }

    fun refreshInterface() {
        furnishMenu()
        frontFragment.showContent()
    }

    fun showConfirmationBar(onConfirm: () -> Unit, onRevert: () -> Unit) {
        binding.mainConfirmationBar.visibility = View.VISIBLE
        binding.mainConfirmButton.setOnClickListener {
            binding.mainConfirmationBar.visibility = View.GONE
            onConfirm()
        }
        binding.mainRevertButton.setOnClickListener {
            binding.mainConfirmationBar.visibility = View.GONE
            onRevert()
        }
    }

    fun furnishMenu() {
        val menuHeader = binding.mainMenu.getHeaderView(0)
        val imageView = menuHeader.findViewById<ImageView>(R.id.menuHeader_image)
        val mainTitle = menuHeader.findViewById<TextView>(R.id.menuHeader_title)
        imageView.visibility = ImageView.GONE
        mainTitle.text = ""
        if (Global.gc != null) {
            val mediaList = MediaList(Global.gc)
            Global.gc.accept(mediaList)
            mediaList.getRandomPreviewMedia()?.let { media ->
                showImage(media, imageView, Image.DARK)
                imageView.visibility = ImageView.VISIBLE
                imageView.setOnClickListener {
                    FindStack(Global.gc, media, true)
                    val intent = Intent(this, MediaActivity::class.java)
                    startActivity(intent)
                }
            }
            mainTitle.text = Global.settings.getCurrentTree().title ?: ""

            val saveButton = menuHeader.findViewById<Button>(R.id.menuHeader_save)
            saveButton.visibility = if (Global.edited) View.VISIBLE else View.GONE
            saveButton.setOnClickListener {
                TreeUtil.save(false)
                saveButton.visibility = View.GONE
            }

            updateMenuCount(R.id.menu_persons, Global.gc.people.size)
            updateMenuCount(R.id.menu_families, Global.gc.families.size)
            updateMenuCount(R.id.menu_media, MediaList(Global.gc).apply { Global.gc.accept(this) }.list.size)
            updateMenuCount(R.id.menu_notes, NoteList().apply { Global.gc.accept(this) }.noteList.size)
            updateMenuCount(R.id.menu_sources, Global.gc.sources.size)
            updateMenuCount(R.id.menu_repositories, Global.gc.repositories.size)
            updateMenuCount(R.id.menu_submitters, Global.gc.submitters.size)
        }
    }

    private fun updateMenuCount(itemId: Int, count: Int) {
        val item = binding.mainMenu.menu.findItem(itemId)
        val actionView = item?.actionView
        if (actionView is android.view.ViewGroup) {
            val textView = actionView.findViewById<TextView>(R.id.menu_item_text)
            textView?.text = count.toString()
        } else if (actionView is TextView) {
            actionView.text = count.toString()
        }
    }

    override fun onResume() {
        super.onResume()
        if (Global.gc != null) {
            refreshInterface()
            GedcomScripts.handlePendingScript(this)
        }
    }

    private fun post(runnable: Runnable) {
        binding.root.post(runnable)
    }
}
