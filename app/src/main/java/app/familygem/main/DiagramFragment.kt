package app.familygem.main

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathDashPathEffect
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.view.ContextMenu
import android.view.DragEvent
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.View.GONE
import android.view.View.VISIBLE
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.IntentCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.text.TextUtilsCompat
import androidx.core.view.GravityCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import app.familygem.DateConverter
import app.familygem.DiagramSettingsActivity
import app.familygem.Global
import app.familygem.Memory
import app.familygem.NewRelativeDialog
import app.familygem.PersonEditorActivity
import app.familygem.R
import app.familygem.U
import app.familygem.constant.Choice
import app.familygem.constant.Extra
import app.familygem.constant.FileType
import app.familygem.constant.Relation
import app.familygem.databinding.DiagramFragmentBinding
import app.familygem.detail.FamilyActivity
import app.familygem.profile.ProfileActivity
import app.familygem.util.ChangeUtil
import app.familygem.util.FamilyUtil
import app.familygem.util.FileUtil
import app.familygem.util.GedcomScripts
import app.familygem.util.InsetsUtil
import app.familygem.util.PersonUtil
import app.familygem.util.TreeUtil
import app.familygem.util.Util.confirmDelete
import app.familygem.util.delete
import app.familygem.util.getFamilyLabels
import app.familygem.util.getSpouseRefs
import app.familygem.util.sex
import app.familyirth.engine.InheritanceCalculator
import graph.gedcom.Bond
import graph.gedcom.CurveLine
import graph.gedcom.Graph
import graph.gedcom.Line
import graph.gedcom.Metric
import graph.gedcom.PersonNode
import graph.gedcom.Util
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.folg.gedcom.model.EventFact
import org.folg.gedcom.model.Family
import org.folg.gedcom.model.Media
import org.folg.gedcom.model.Person
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class DiagramFragment : BaseFragment(R.layout.diagram_fragment) {

    private lateinit var binding: DiagramFragmentBinding
    private var graph = Graph() 
    private lateinit var moveLayout: MoveLayout
    private lateinit var box: RelativeLayout
    private var fulcrumView: GraphicPerson? = null
    private var glow: FulcrumGlow? = null
    private lateinit var lines: Lines
    private lateinit var backLines: Lines
    private lateinit var bondLines: BondLines
    private lateinit var duplicateLines: DuplicateLines
    private var density = 0f
    private var lineStroke = 0 // Lines thickness, in pixels
    private var lineDash = 0 // Dashed lines interval
    private var glowSpace = 0 // Space to display glow around cards
    private var popup: View? = null // Suggestion balloon
    private var printing = false // We are generating a PNG or PDF
    private val leftToRight = TextUtilsCompat.getLayoutDirectionFromLocale(Locale.getDefault()) == View.LAYOUT_DIRECTION_LTR
    private var diagramJob: Job? = null
    private val graphicNodes: MutableList<GraphicMetric> = ArrayList()
    private val loadingImages: MutableList<Pair<Media, ImageView>> = ArrayList()
    private var inheritanceResult: InheritanceCalculator.CalculationResult? = null

    companion object {
        @JvmField
        var staticMaxBitmapSize = 0f
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        super.onCreateView(inflater, container, savedInstanceState)
        density = resources.displayMetrics.density
        lineStroke = toPx(2f)
        lineDash = toPx(4f)
        glowSpace = toPx(35f)

        binding = DiagramFragmentBinding.inflate(inflater, container, false)
        binding.diagramHamburger.setOnClickListener {
            val drawer = requireActivity().findViewById<DrawerLayout>(R.id.main_layout)
            drawer.openDrawer(GravityCompat.START)
        }
        binding.diagramOptions.setOnClickListener {
            val settings = PopupMenu(context(), it)
            val menu = settings.menu
            menu.add(0, 3, 0, R.string.inheritance_settings)
            menu.add(0, 4, 0, R.string.scripts)
            menu.add(0, 0, 0, R.string.diagram_settings)
            if (Global.gc.people.isNotEmpty()) {
                menu.add(0, 1, 0, R.string.export_png)
                menu.add(0, 2, 0, R.string.export_pdf)
            }
            settings.show()
            settings.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    0 -> startActivity(Intent(context(), DiagramSettingsActivity::class.java))
                    3 -> app.familyirth.ui.InheritanceUtil.showSettingsDialog(context()) { refreshAll() }
                    4 -> GedcomScripts.showScriptsDialog(context(), Global.settings.openTree) { refreshAll() }
                    1 -> generatePng() 
                    2 -> generatePdf() 
                    else -> return@setOnMenuItemClickListener false
                }
                true
            }
        }
        moveLayout = binding.diagramFrame
        moveLayout.graph = graph
        box = binding.diagramBox
        interfacer = { insets ->
            binding.diagramFrame.setPadding(insets.left, insets.top, insets.right, insets.bottom)
            binding.diagramHamburger.updateLayoutParams<ViewGroup.MarginLayoutParams> { leftMargin = insets.left; topMargin = insets.top }
            binding.diagramOptions.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = insets.top; rightMargin = insets.right }
        }
        (requireActivity() as? MainActivity)?.lastInsets?.let { interfacer?.invoke(it) }
        return binding.root
    }

    private fun context(): Context {
        return context ?: Global.context
    }

    override fun onResume() {
        mayShow = mayShow || (graph.fulcrum == null) || (graph.fulcrum.id != Global.indi) || (graph.whichFamily != Global.familyNum)
        super.onResume() 
        box.postDelayed({
            if (binding.diagramWheel.root.isVisible && diagramJob != null && diagramJob!!.isCancelled) {
                startDiagram()
            }
        }, 1000)
    }

    override fun showContent() {
        startDiagram()
    }

    private fun startDiagram() {
        val ids = arrayOf(Global.indi, Global.settings.currentTree.root, TreeUtil.findRootId(Global.gc))
        var fulcrum: Person? = null
        for (id in ids) {
            fulcrum = Global.gc.getPerson(id)
            if (fulcrum != null) {
                val spouseRefs = fulcrum.getSpouseFamilies(Global.gc).firstOrNull()?.getSpouseRefs()
                if (spouseRefs != null && spouseRefs.indexOfFirst { it.ref == id } >= 2) {
                    fulcrum = Global.gc.getPerson(spouseRefs[0].ref)
                    if (fulcrum != null) break
                } else break
            }
        }
        if (fulcrum == null) {
            box.removeAllViews()
            val button = LayoutInflater.from(context()).inflate(R.layout.diagram_button, box, false)
            button.findViewById<View>(R.id.diagram_new).setOnClickListener {
                startActivity(Intent(context(), PersonEditorActivity::class.java))
            }
            SuggestionPopup(context(), button, R.string.new_person)
            if (!Global.settings.expert) binding.diagramOptions.visibility = View.GONE
        } else {
            binding.diagramWheel.root.visibility = View.VISIBLE
            val previousJob = diagramJob
            Global.indi = fulcrum.id
            diagramJob = lifecycleScope.launch {
                previousJob?.cancelAndJoin()
                val newGraph = Graph()
                if (staticMaxBitmapSize > 0f) newGraph.maxBitmapSize = staticMaxBitmapSize
                graph = newGraph
                moveLayout.graph = newGraph
                withContext(Dispatchers.Default) {
                    val settings = Global.settings.diagram
                    newGraph.setGedcom(Global.gc).setLayoutDirection(leftToRight)
                        .maxAncestors(settings.ancestors)
                        .maxGreatUncles(settings.uncles)
                        .displaySpouses(settings.spouses)
                        .maxDescendants(settings.descendants)
                        .maxSiblingsNephews(settings.siblings)
                        .maxUnclesCousins(settings.cousins)
                        .displayNumbers(settings.numbers)
                        .displayDuplicateLines(settings.duplicates)
                        .showFamily(Global.familyNum)
                        .startFrom(fulcrum)
                    drawDiagram(newGraph)
                }
            }
        }
    }

    private suspend fun drawDiagram(currentGraph: Graph) {
        inheritanceResult = if (Global.settings.diagram.showInheritance) {
            val calculator = InheritanceCalculator(Global.gc)
            val fulcrumPerson = currentGraph.personNodes.find { it.isFulcrumNode }?.person ?: Global.gc.getPerson(Global.indi)
            if (fulcrumPerson != null) {
                try {
                    calculator.calculate(fulcrumPerson)
                } catch (e: Exception) {
                    e.printStackTrace()
                    null
                }
            } else null
        } else {
            null
        }

        withContext(Dispatchers.Main) {
            graphicNodes.clear()
            loadingImages.clear()
            for (personNode in currentGraph.personNodes) {
                if (personNode.mini) graphicNodes.add(GraphicMiniCard(context(), personNode))
                else graphicNodes.add(GraphicPerson(context(), personNode))
            }
            graphicNodes.forEach {
                it.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.AT_MOST)
                it.layout(0, 0, it.measuredWidth, it.measuredHeight)
            }
            loadingImages.forEach {
                FileUtil.showImage(it.first, it.second)
            }
            binding.diagramWheel.root.setOnClickListener {
                loadingImages.forEach { it.second.tag = R.id.tag_object }
            }
        }

        do {
            delay(100) 
            var imageToLoad = false
            withContext(Dispatchers.Main) {
                for (it in loadingImages) {
                    if (it.second.tag != R.id.tag_object) {
                        imageToLoad = true
                        break
                    }
                }
            }
            if (!imageToLoad) break
        } while (true)

        if (graphicNodes.size == 1) {
            withContext(Dispatchers.Main) {
                val singleNode = graphicNodes[0]
                singleNode.id = R.id.tag_fulcrum
                box.removeAllViews()
                val popupLayout = SuggestionPopup(context(), singleNode, R.string.long_press_menu)
                if (fulcrumView != null) {
                    box.post {
                        val glowParams = ConstraintLayout.LayoutParams(singleNode.width + glowSpace * 2, singleNode.height + glowSpace * 2)
                        glowParams.topToTop = R.id.tag_fulcrum
                        glowParams.bottomToBottom = R.id.tag_fulcrum
                        glowParams.startToStart = ConstraintLayout.LayoutParams.PARENT_ID
                        glowParams.endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
                        fulcrumView!!.metric.width = toDp(singleNode.width)
                        fulcrumView!!.metric.height = toDp(singleNode.height)
                        popupLayout.addView(FulcrumGlow(context), 0, glowParams)
                    }
                }
                binding.diagramWheel.root.visibility = View.GONE
            }
        } else { 
            withContext(Dispatchers.Main) {
                graphicNodes.forEach {
                    it.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
                    it.metric.width = toDp(it.measuredWidth)
                    it.metric.height = toDp(it.measuredHeight)
                }
            }
            withContext(Dispatchers.Default) {
                currentGraph.initNodes() 
                for (bond in currentGraph.bonds) {
                    withContext(Dispatchers.Main) {
                        graphicNodes.add(GraphicBond(context(), bond))
                    }
                }
                currentGraph.placeNodes() 
            }
            withContext(Dispatchers.Main) {
                box.removeAllViews()
                lines = Lines(context(), currentGraph.lines, dashed = false)
                box.addView(lines, 0)
                backLines = Lines(context(), currentGraph.backLines, true)
                box.addView(backLines, 0)
                bondLines = BondLines(context(), currentGraph)
                box.addView(bondLines, 0)
                duplicateLines = DuplicateLines(context(), currentGraph)
                box.addView(duplicateLines, 0)
                val fView = fulcrumView
                if (fView != null) {
                    val fulcrumNode = fView.metric as PersonNode
                    val glowParams = RelativeLayout.LayoutParams(toPx(fulcrumNode.width) + glowSpace * 2, toPx(fulcrumNode.height) + glowSpace * 2)
                    glowParams.rightMargin = -glowSpace
                    glowParams.bottomMargin = -glowSpace
                    box.addView(FulcrumGlow(context()), 0, glowParams)
                }
                displaceDiagram(currentGraph)
            }
        }
    }

    private fun refreshInheritance() {
        val calculator = InheritanceCalculator(Global.gc)
        val fulcrumPerson = graph.personNodes.find { it.isFulcrumNode }?.person ?: Global.gc.getPerson(Global.indi)
        inheritanceResult = if (Global.settings.diagram.showInheritance && fulcrumPerson != null) {
            try {
                calculator.calculate(fulcrumPerson)
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        } else {
            null
        }
        graphicNodes.forEach {
            (it as? GraphicPerson)?.updateInheritance()
            (it as? GraphicMiniCard)?.updateInheritance()
        }
    }

    private fun displaceDiagram(currentGraph: Graph) {
        graphicNodes.forEach {
            val params = it.layoutParams as RelativeLayout.LayoutParams
            params.leftMargin = toPx(it.metric.x)
            params.topMargin = toPx(it.metric.y)
            box.addView(it)
        }
        val fView = fulcrumView
        if (fView != null) {
            val glowParams = glow!!.layoutParams as RelativeLayout.LayoutParams
            glowParams.leftMargin = toPx(fView.metric.x) - glowSpace
            glowParams.topMargin = toPx(fView.metric.y) - glowSpace
        }
        moveLayout.childWidth = toPx(currentGraph.width) + box.paddingStart * 2
        moveLayout.childHeight = toPx(currentGraph.height) + box.paddingTop * 2
        lines.refresh()
        backLines.refresh()
        bondLines.refresh()
        duplicateLines.refresh()
        binding.diagramWheel.root.visibility = View.GONE
        val scale = moveLayout.minimumScale()
        val padding = box.paddingTop * scale
        val fMetric = fulcrumView?.metric
        if (fMetric != null) {
            moveLayout.panTo(
                (toPx(fMetric.centerX()) * scale - moveLayout.width / 2 + padding).toInt(),
                (toPx(fMetric.centerY()) * scale - moveLayout.height / 2 + padding).toInt()
            )
        }
    }

    private fun refreshAll() {
        startDiagram()
        (requireActivity() as MainActivity).furnishMenu()
    }

    override fun onPause() {
        super.onPause()
        if (diagramJob != null && diagramJob!!.isActive) diagramJob!!.cancel()
    }

    inner class SuggestionPopup(context: Context, private val childView: View, suggestion: Int) : ConstraintLayout(context) {
        init {
            LayoutInflater.from(context).inflate(R.layout.popup_layout, this, true)
            box.addView(this)
            val nodeParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            nodeParams.topToBottom = R.id.popup_layout
            nodeParams.startToStart = LayoutParams.PARENT_ID
            nodeParams.endToEnd = LayoutParams.PARENT_ID
            addView(childView, nodeParams)
            popup = findViewById(R.id.popup_layout)
            popup?.findViewById<TextView>(R.id.popup_text)?.setText(suggestion)
            popup?.visibility = INVISIBLE
            popup?.setOnTouchListener { view, event ->
                view.performClick() 
                if (event.action == MotionEvent.ACTION_DOWN) {
                    view.visibility = INVISIBLE
                    return@setOnTouchListener true
                }
                false
            }
            postDelayed({
                moveLayout.childWidth = box.width
                moveLayout.childHeight = box.height
                moveLayout.displayAll()
            }, 100)
            popup?.postDelayed({ popup?.visibility = VISIBLE }, 1000)
        }

        override fun invalidate() {
            if (printing) {
                popup!!.visibility = GONE
                glow?.visibility = GONE
                childView.invalidate()
            }
        }
    }

    inner class FulcrumGlow(context: Context?) : View(context) {
        private var paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var bmf = BlurMaskFilter(toPx(25f).toFloat(), BlurMaskFilter.Blur.NORMAL)
        private var extend = toPx(5f) 

        init {
            glow = this
        }

        override fun onDraw(canvas: Canvas) {
            paint.color = ResourcesCompat.getColor(resources, R.color.accent, null)
            paint.maskFilter = bmf
            setLayerType(LAYER_TYPE_SOFTWARE, paint)
            canvas.drawRect(
                (glowSpace - extend).toFloat(), (glowSpace - extend).toFloat(),
                (toPx(fulcrumView!!.metric.width) + glowSpace + extend).toFloat(),
                (toPx(fulcrumView!!.metric.height) + glowSpace + extend).toFloat(), paint
            )
        }

        override fun invalidate() {
            if (printing) {
                visibility = GONE
            }
        }
    }

    abstract class GraphicMetric(context: Context, val metric: Metric) : RelativeLayout(context) {
        init {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }
    }

    inner class GraphicPerson(context: Context, personNode: PersonNode) : GraphicMetric(context, personNode) {
        private val person = personNode.person
        var background: ImageView

        init {
            id = U.extractNum(person.id)
            LayoutInflater.from(context).inflate(R.layout.diagram_card, this, true)
            val border = findViewById<View>(R.id.card_border)
            val sex = person.sex
            if (sex.isMale()) border.setBackgroundResource(R.drawable.person_border_male)
            else if (sex.isFemale()) border.setBackgroundResource(R.drawable.person_border_female)
            else if (sex.isHermaphrodite()) border.setBackgroundResource(R.drawable.person_border_herma)
            else border.setBackgroundResource(R.drawable.person_border_undefined)
            background = findViewById(R.id.card_background)
            if (person.id == Global.indi) {
                background.setBackgroundResource(R.drawable.person_background_selected)
            } else if (personNode.acquired) {
                background.setBackgroundResource(R.drawable.person_background_partner)
            }
            if (personNode.isFulcrumNode) fulcrumView = this
            val imageView = findViewById<ImageView>(R.id.card_picture)
            val media = FileUtil.selectMainImage(person, imageView, show = false)
            if (media != null) loadingImages.add(Pair(media, imageView))
            findViewById<TextView>(R.id.card_name).text = U.properName(person, true)
            val titleView = findViewById<TextView>(R.id.card_title)
            val title = PersonUtil.writeTitles(person)
            if (title.isEmpty()) titleView.visibility = GONE else titleView.text = title
            val dataView = findViewById<TextView>(R.id.card_data)
            val data = U.twoDates(person, true)
            if (data.isEmpty()) dataView.visibility = GONE else {
                dataView.text = data
                U.applyDateConversionListener(dataView, person)
            }
            if (!U.isDead(person)) findViewById<View>(R.id.card_mourn).visibility = GONE

            inheritanceResult?.let { updateInheritance() }
            
            if (Global.settings.diagram.displayIconBar) {
                val iconBar = findViewById<LinearLayout>(R.id.card_icon_bar)
                iconBar.visibility = VISIBLE
                val iconLife = findViewById<ImageView>(R.id.icon_life)
                val iconReligion = findViewById<ImageView>(R.id.icon_religion)
                val iconLiberty = findViewById<ImageView>(R.id.icon_liberty)
                val iconSex = findViewById<ImageView>(R.id.icon_sex)
                val iconPregnancy = findViewById<ImageView>(R.id.icon_pregnancy)

                fun updateIcons() {
                    // Life
                    val isDead = U.isDead(person)
                    val isDisa = person.eventsFacts.any { it.tag == "_DISA" && it.value == "Y" }
                    iconLife.setImageResource(when {
                        isDead -> R.drawable.defunto
                        isDisa -> R.drawable.ic_disappeared
                        else -> R.drawable.menu_persona
                    })
                    findViewById<View>(R.id.card_mourn).visibility = if (isDead) VISIBLE else GONE
                    // Religion
                    val religionFact = person.eventsFacts.find { it.tag == "RELI" }?.value ?: "Islam"
                    iconReligion.setImageResource(when(religionFact.lowercase()) {
                        "islam" -> R.drawable.ic_religion_islam
                        "christianity" -> R.drawable.ic_religion_christianity
                        "judaism" -> R.drawable.ic_religion_judaism
                        else -> R.drawable.ic_religion_other
                    })
                    // Liberty
                    val freedomFact = person.eventsFacts.find { it.tag == "_FREE" }?.value
                    iconLiberty.setImageResource(when {
                        "oum al-walad".equals(freedomFact, true) -> R.drawable.ic_freedom_oum_al_walad
                        "mou3taq".equals(freedomFact, true) -> R.drawable.ic_freedom_mou3taq
                        listOf("slave", "raqeeq", "amat").any { it.equals(freedomFact, true) } -> R.drawable.ic_freedom_slave
                        else -> R.drawable.ic_freedom_free
                    })
                    // Sex
                    val sex = person.sex
                    iconSex.setImageResource(when {
                        sex.isMale() -> R.drawable.ic_sex_male
                        sex.isFemale() -> R.drawable.ic_sex_female
                        sex.isHermaphrodite() -> R.drawable.ic_sex_herma
                        else -> R.drawable.ic_sex_unknown
                    })
                    iconSex.visibility = VISIBLE
                    // Pregnancy
                    val isPreg = person.eventsFacts.any { it.tag == "_PREG" && it.value == "Y" }
                    val canBePreg = person.sex.isFemale()
                    iconPregnancy.visibility = if (canBePreg && (isPreg || Global.settings.diagram.interactiveIconBar || Global.settings.diagram.displayIconBar)) VISIBLE else GONE
                    iconPregnancy.alpha = if (isPreg) 1f else 0.3f
                }
                updateIcons()

                if (Global.settings.diagram.interactiveIconBar) {
                    iconLife.setOnClickListener {
                        val isDead = U.isDead(person)
                        val isDisa = person.eventsFacts.any { it.tag == "_DISA" && it.value == "Y" }

                        // Cycle: Living -> Dead -> Disappeared -> Living
                        if (!isDead && !isDisa) { // Living -> Dead
                            val death = EventFact()
                            death.tag = "DEAT"
                            person.addEventFact(death)
                        } else if (isDead) { // Dead -> Disappeared
                            person.eventsFacts.removeAll { it.tag == "DEAT" || it.tag == "BURI" }
                            val disa = EventFact()
                            disa.tag = "_DISA"
                            disa.value = "Y"
                            person.addEventFact(disa)
                        } else { // Disappeared -> Living
                            person.eventsFacts.removeAll { it.tag == "_DISA" }
                        }
                        TreeUtil.save(true, person)
                        updateIcons()
                        refreshInheritance()
                    }
                    iconReligion.setOnClickListener {
                        val religions = listOf("Islam", "Christianity", "Judaism", "Other")
                        val current = person.eventsFacts.find { it.tag == "RELI" }?.value ?: "Islam"
                        var nextIndex = religions.indexOfFirst { it.equals(current, true) } + 1
                        if (nextIndex >= religions.size) nextIndex = 0
                        PersonUtil.saveFact(person, "RELI", religions[nextIndex])
                        TreeUtil.save(true, person)
                        updateIcons()
                        refreshInheritance()
                    }
                    iconLiberty.setOnClickListener {
                        val isFemale = person.sex.isFemale()
                        val freedomOptions = if (isFemale) {
                            listOf("Free", "Amat", "Oum al-walad", "Mou3taq")
                        } else {
                            listOf("Free", "Raqeeq", "Mou3taq")
                        }
                        val current = person.eventsFacts.find { it.tag == "_FREE" }?.value ?: "Free"
                        var nextIndex = freedomOptions.indexOfFirst { it.equals(current, true) } + 1
                        if (nextIndex <= 0 || nextIndex >= freedomOptions.size) nextIndex = 0

                        val next = freedomOptions[nextIndex]
                        PersonUtil.saveFact(person, "_FREE", next)

                        TreeUtil.save(true, person)
                        updateIcons()
                        refreshInheritance()
                    }
                    iconSex.setOnClickListener {
                        val currentSex = person.sex
                        val nextSexValue = when {
                            currentSex.isMale() -> "F"
                            currentSex.isFemale() -> "U"
                            currentSex.isUndefined() -> "H"
                            currentSex.isHermaphrodite() -> "M"
                            else -> "M"
                        }
                        PersonUtil.saveFact(person, "SEX", nextSexValue)
                        PersonUtil.saveFact(person, "_HERM", null) // Cleanup legacy if exists
                        FamilyUtil.updateSpouseRoles(person)
                        if (nextSexValue != "F") {
                            PersonUtil.saveFact(person, "_PREG", null)
                        }
                        TreeUtil.save(true, person)
                        val sex = person.sex
                        if (sex.isMale()) border.setBackgroundResource(R.drawable.person_border_male)
                        else if (sex.isFemale()) border.setBackgroundResource(R.drawable.person_border_female)
                        else if (sex.isHermaphrodite()) border.setBackgroundResource(R.drawable.person_border_herma)
                        else border.setBackgroundResource(R.drawable.person_border_undefined)
                        updateIcons()
                        refreshInheritance()
                    }
                    iconPregnancy.setOnClickListener {
                        if (person.sex.isFemale()) {
                            val isPreg = person.eventsFacts.any { it.tag == "_PREG" && it.value == "Y" }
                            PersonUtil.saveFact(person, "_PREG", if (isPreg) null else "Y")
                            TreeUtil.save(true, person)
                            updateIcons()
                            refreshInheritance()
                        }
                    }
                }
            }

            layoutDirection = LAYOUT_DIRECTION_LOCALE
            registerForContextMenu(this)
            setOnClickListener {
                if (diagramJob == null || !diagramJob!!.isActive) { 
                    if (person.id == Global.indi) {
                        Memory.setLeader(person)
                        startActivity(Intent(getContext(), ProfileActivity::class.java))
                    } else {
                        clickCard(person)
                    }
                }
            }
        }

        fun updateInheritance() {
            val inheritanceView = findViewById<TextView>(R.id.card_inheritance)
            val barContainer = findViewById<View>(R.id.inheritance_bar_container)
            val barFill = findViewById<View>(R.id.inheritance_bar_fill)
            val barEmpty = findViewById<View>(R.id.inheritance_bar_empty)
            val heirShare = inheritanceResult?.heirs?.find { it.person.id == person.id }
            if (heirShare != null) {
                inheritanceView?.visibility = VISIBLE
                barContainer?.visibility = if (Global.settings.diagram.showInheritanceBar) VISIBLE else GONE
                val ratio = (heirShare.finalPart.toDouble() / heirShare.finalBase.toDouble())
                val percentage = String.format(Locale.getDefault(), "%.1f%%", ratio * 100)
                
                barFill?.let { fill ->
                    barEmpty?.let { empty ->
                        fill.layoutParams = (fill.layoutParams as LinearLayout.LayoutParams).apply { weight = ratio.toFloat() }
                        empty.layoutParams = (empty.layoutParams as LinearLayout.LayoutParams).apply { weight = (1.0 - ratio).toFloat() }
                    }
                }
                
                var label = when (heirShare.label) {
                    "0" -> getString(R.string.mahjub)
                    "gharib" -> getString(R.string.gharib)
                    "reste" -> getString(R.string.asabah)
                    "1/3 residue" -> if (Locale.getDefault().language == "fr") "1/3 du reste" else "1/3 " + getString(R.string.residue).lowercase()
                    "1/3 mushtarakah" -> "1/3 " + getString(R.string.mushtarakah).lowercase()
                    "ibn_mubarak" -> getString(R.string.ibn_mubarak)
                    "akh_mubarak" -> getString(R.string.akh_mubarak)
                    else -> heirShare.label
                }
                if (heirShare.groupId != -1) {
                    label += " " + getString(R.string.to_share)
                }
                inheritanceView?.text = getString(R.string.inheritance_display, label, heirShare.finalPart, heirShare.finalBase, percentage)
            } else {
                inheritanceView?.visibility = GONE
                barContainer?.visibility = GONE
            }
        }

        override fun invalidate() {
            if (printing) {
                if ((metric as PersonNode).acquired)
                    background.setBackgroundResource(R.drawable.person_background_partner_print)
                else 
                    background.setBackgroundResource(R.drawable.person_background)
            }
        }
    }

    inner class GraphicBond(context: Context, bond: Bond) : GraphicMetric(context, bond) {
        private var hearth: View? = null

        init {
            val bondLayout = RelativeLayout(context)
            addView(bondLayout, LayoutParams(toPx(bond.width), toPx(bond.height)))
            val familyNode = bond.familyNode
            if (bond.marriageDate == null) {
                hearth = View(context)
                hearth!!.setBackgroundResource(R.drawable.diagram_hearth)
                val diameter = toPx((if (familyNode.mini) Util.MINI_HEARTH_DIAMETER else Util.HEARTH_DIAMETER).toFloat())
                val hearthParams = LayoutParams(diameter, diameter)
                hearthParams.topMargin = toPx(familyNode.centerRelY()) - diameter / 2
                hearthParams.addRule(CENTER_HORIZONTAL)
                bondLayout.addView(hearth, hearthParams)
            } else {
                val year = TextView(context)
                year.setBackgroundResource(R.drawable.diagram_year_oval)
                year.gravity = Gravity.CENTER
                year.text = DateConverter(bond.marriageDate).writeDate(true)
                year.textSize = 13f
                year.setOnLongClickListener {
                    val dc = DateConverter(bond.marriageDate)
                    if (dc.firstDate.date != null) {
                        Toast.makeText(context, dc.writeConvertedDate(), Toast.LENGTH_LONG).show()
                        true
                    } else false
                }
                year.setOnClickListener { this@GraphicBond.performClick() }
                val yearParams = LayoutParams(LayoutParams.MATCH_PARENT, toPx(Util.MARRIAGE_HEIGHT.toFloat()))
                yearParams.topMargin = toPx(bond.centerRelY() - Util.MARRIAGE_HEIGHT / 2)
                bondLayout.addView(year, yearParams)
            }
            setOnClickListener {
                Memory.setLeader(familyNode.spouseFamily)
                startActivity(Intent(context, FamilyActivity::class.java))
            }
        }

        override fun invalidate() {
            if (printing && hearth != null) {
                hearth!!.setBackgroundResource(R.drawable.diagram_hearth_print)
            }
        }
    }

    inner class GraphicMiniCard(context: Context, personNode: PersonNode) : GraphicMetric(context, personNode) {
        private val person = personNode.person
        private val layout: RelativeLayout

        init {
            LayoutInflater.from(context).inflate(R.layout.diagram_minicard, this, true)
            layout = findViewById(R.id.minicard)
            val miniCardText = findViewById<TextView>(R.id.minicard_text)
            miniCardText.text = if (personNode.amount > 100) "100+" else personNode.amount.toString()
            val sex = person.sex
            if (sex.isMale()) miniCardText.setBackgroundResource(R.drawable.person_border_male)
            else if (sex.isFemale()) miniCardText.setBackgroundResource(R.drawable.person_border_female)
            else if (sex.isHermaphrodite()) miniCardText.setBackgroundResource(R.drawable.person_border_herma)
            else miniCardText.setBackgroundResource(R.drawable.person_border_undefined)
            if (person.id == Global.indi) {
                layout.setBackgroundResource(R.drawable.person_background_selected)
            } else if (personNode.acquired) {
                layout.setBackgroundResource(R.drawable.person_background_partner)
            }
            setOnClickListener { if (diagramJob == null || !diagramJob!!.isActive) clickCard(person) }
            
            inheritanceResult?.let { updateInheritance() }
        }

        fun updateInheritance() {
            val inheritanceView = findViewById<TextView>(R.id.card_inheritance)
            val barContainer = findViewById<View>(R.id.inheritance_bar_container)
            val barFill = findViewById<View>(R.id.inheritance_bar_fill)
            val barEmpty = findViewById<View>(R.id.inheritance_bar_empty)
            val heirShare = inheritanceResult?.heirs?.find { it.person.id == person.id }
            if (heirShare != null) {
                inheritanceView?.visibility = VISIBLE
                barContainer?.visibility = if (Global.settings.diagram.showInheritanceBar) VISIBLE else GONE
                val ratio = (heirShare.finalPart.toDouble() / heirShare.finalBase.toDouble())
                val percentage = String.format(Locale.getDefault(), "%.1f%%", ratio * 100)

                barFill?.let { fill ->
                    barEmpty?.let { empty ->
                        fill.layoutParams = (fill.layoutParams as LinearLayout.LayoutParams).apply { weight = ratio.toFloat() }
                        empty.layoutParams = (empty.layoutParams as LinearLayout.LayoutParams).apply { weight = (1.0 - ratio).toFloat() }
                    }
                }

                var label = when (heirShare.label) {
                    "0" -> getString(R.string.mahjub)
                    "gharib" -> getString(R.string.gharib)
                    "reste" -> getString(R.string.asabah)
                    "1/3 residue" -> if (Locale.getDefault().language == "fr") "1/3 du reste" else "1/3 " + getString(R.string.residue).lowercase()
                    "1/3 mushtarakah" -> "1/3 " + getString(R.string.mushtarakah).lowercase()
                    "ibn_mubarak" -> getString(R.string.ibn_mubarak)
                    "akh_mubarak" -> getString(R.string.akh_mubarak)
                    else -> heirShare.label
                }
                if (heirShare.groupId != -1) {
                    label += " " + getString(R.string.to_share)
                }
                inheritanceView?.text = getString(R.string.inheritance_display, label, heirShare.finalPart, heirShare.finalBase, percentage)
            } else {
                inheritanceView?.visibility = GONE
                barContainer?.visibility = GONE
            }
        }

        override fun invalidate() {
            if (printing) {
                if ((metric as PersonNode).acquired)
                    layout.setBackgroundResource(R.drawable.person_background_partner_print)
                else
                    layout.setBackgroundResource(R.drawable.person_background)
            }
        }
    }

    inner class Lines(context: Context, private val lineGroups: List<Set<Line>>, private val dashed: Boolean) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paths: MutableList<Path> = ArrayList() 
        private val matrix = Matrix()
        private var lastMaxBitmap = 0f

        init {
            paint.style = Paint.Style.STROKE
        }

        fun refresh() {
            paint.color = ResourcesCompat.getColor(resources, if (printing) R.color.diagram_lines_print else R.color.diagram_lines_screen, null)
            paths.clear() 
            for ((pathNum, lineGroup) in lineGroups.withIndex()) {
                if (pathNum >= paths.size) paths.add(Path())
                val path = paths[pathNum]
                for (line in lineGroup) {
                    val x1 = toPxFloat(line.x1)
                    val y1 = toPxFloat(line.y1)
                    val x2 = toPxFloat(line.x2)
                    val y2 = toPxFloat(line.y2)
                    path.moveTo(x1, y1)
                    if (line is CurveLine) {
                        path.cubicTo(x1, y2, x2, y1, x2, y2)
                    } else { 
                        path.lineTo(x2, y2)
                    }
                }
            }
            var stroke = lineStroke.toFloat()
            val dashIntervals = floatArrayOf(lineDash.toFloat(), lineDash.toFloat())
            val biggestPath = graph.biggestPathSize
            lastMaxBitmap = graph.maxBitmapSize
            val maxBitmap = lastMaxBitmap
            if (maxBitmap > 0 && biggestPath > maxBitmap) {
                val factor = maxBitmap / biggestPath
                matrix.setScale(factor, factor)
                for (path in paths) {
                    path.transform(matrix)
                }
                stroke *= factor
                dashIntervals[0] *= factor
                dashIntervals[1] *= factor
            }
            paint.strokeWidth = stroke
            if (dashed) paint.pathEffect = DashPathEffect(dashIntervals, 0f)

            updateLayoutParams<RelativeLayout.LayoutParams> {
                width = toPx(graph.width)
                height = toPx(graph.height)
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val biggestPath = graph.biggestPathSize
            val maxBitmap = lastMaxBitmap
            if (maxBitmap > 0 && biggestPath > maxBitmap) {
                val factor = biggestPath / maxBitmap
                matrix.setScale(factor, factor)
                canvas.concat(matrix)
            }
            paths.forEach {
                canvas.drawPath(it, paint)
            }
        }
    }

    inner class BondLines(context: Context, private val currentGraph: Graph) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = toPxFloat(3f)
        }
        private val matrix = Matrix()
        private var lastMaxBitmap = 0f
        private val slaveEffect: PathDashPathEffect
        private val liberatedEffect: PathDashPathEffect
        private val bondPath = Path()

        init {
            val linkPath = Path().apply {
                addOval(0f, 0f, toPxFloat(10f), toPxFloat(5f), Path.Direction.CW)
            }
            slaveEffect = PathDashPathEffect(linkPath, toPxFloat(8f), 0f, PathDashPathEffect.Style.ROTATE)
            val brokenLinkPath = Path().apply {
                addArc(0f, 0f, toPxFloat(10f), toPxFloat(5f), 30f, 120f)
                addArc(0f, 0f, toPxFloat(10f), toPxFloat(5f), 210f, 120f)
            }
            liberatedEffect = PathDashPathEffect(brokenLinkPath, toPxFloat(12f), 0f, PathDashPathEffect.Style.ROTATE)
        }

        fun refresh() {
            lastMaxBitmap = currentGraph.maxBitmapSize
            updateLayoutParams<RelativeLayout.LayoutParams> {
                width = toPx(currentGraph.width)
                height = toPx(currentGraph.height)
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val biggestPath = currentGraph.biggestPathSize
            val maxBitmap = lastMaxBitmap
            if (maxBitmap > 0 && biggestPath > maxBitmap) {
                val factor = biggestPath / maxBitmap
                matrix.setScale(factor, factor)
                canvas.concat(matrix)
            }
            for (node in currentGraph.personNodes) {
                val person = node.person ?: continue
                val freedom = person.eventsFacts.find { it.tag == "_FREE" }?.value ?: "Free"
                if (freedom.equals("Free", true)) continue
                val masterFact = person.eventsFacts.find { it.tag == "_MASTER" || it.tag == "_LIBERATOR" } ?: continue
                var masterId = masterFact.value ?: continue
                if (masterId.startsWith("@")) masterId = masterId.substring(1, masterId.length - 1)
                val targetNode = currentGraph.personNodes.find { it.person?.id == masterId } ?: continue
                bondPath.reset()
                bondPath.moveTo(toPxFloat(node.centerX()), toPxFloat(node.centerY()))
                bondPath.lineTo(toPxFloat(targetNode.centerX()), toPxFloat(targetNode.centerY()))
                paint.pathEffect = if (masterFact.tag == "_MASTER") slaveEffect else liberatedEffect
                paint.color = if (masterFact.tag == "_MASTER") Color.BLACK else Color.GRAY
                canvas.drawPath(bondPath, paint)
            }
        }
    }

    inner class DuplicateLines(context: Context, private val currentGraph: Graph) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paths: MutableList<Path> = ArrayList(3) 
        private val colors = arrayOf(R.color.male, R.color.female, R.color.undefined)

        init {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = toPxFloat(2F)
            paint.strokeCap = Paint.Cap.SQUARE
            repeat(3) { paths.add(Path()) }
        }

        fun refresh() {
            paths.forEach { it.reset() }
            for (line in currentGraph.duplicateLines) {
                val pathNum = when (line.gender) {
                    Util.Gender.MALE -> 0
                    Util.Gender.FEMALE -> 1
                    else -> 2
                }
                val path = paths[pathNum]
                path.moveTo(toPxFloat(line.x1), toPxFloat(line.y1))
                path.quadTo(toPxFloat(line.x3), toPxFloat(line.y3), toPxFloat(line.x2), toPxFloat(line.y2))
            }
            updateLayoutParams<RelativeLayout.LayoutParams> {
                width = toPx(currentGraph.width)
                height = toPx(currentGraph.height)
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            paths.forEachIndexed { i, it ->
                paint.color = ResourcesCompat.getColor(resources, colors[i], null)
                canvas.drawPath(it, paint)
            }
        }
    }

    private fun clickCard(person: Person) {
        if (TreeUtil.isGlobalGedcomOk { selectParentFamily(person) }) selectParentFamily(person)
    }

    private fun selectParentFamily(fulcrum: Person?) {
        val families = fulcrum!!.getParentFamilies(Global.gc)
        if (families.size > 1) {
            AlertDialog.Builder(context()).setTitle(R.string.which_family)
                .setItems(FamilyUtil.listFamilies(families)) { _, which: Int -> completeSelect(fulcrum, which) }.show()
        } else {
            completeSelect(fulcrum, 0)
        }
    }

    private fun completeSelect(fulcrum: Person, whichFamily: Int) {
        Global.indi = fulcrum.id
        Global.familyNum = whichFamily
        startDiagram()
    }

    private fun toDp(pixels: Int): Float {
        return pixels / density
    }

    private fun toPx(dips: Float): Int {
        return (dips * density + 0.5f).toInt()
    }

    private fun toPxFloat(dips: Float): Float {
        return dips * density + 0.5F
    }

    private lateinit var person: Person
    private lateinit var personId: String
    private var parentFam: Family? = null 
    private var spouseFam: Family? = null 

    override fun onCreateContextMenu(menu: ContextMenu, view: View, info: ContextMenu.ContextMenuInfo?) {
        lateinit var personNode: PersonNode
        if (view is GraphicPerson) personNode = view.metric as PersonNode
        person = personNode.person
        if (personNode.origin != null) parentFam = personNode.origin.spouseFamily
        spouseFam = personNode.spouseFamily
        personId = person.id
        val familyLabels = person.getFamilyLabels(context(), spouseFam)
        if (personId == Global.indi && person.getParentFamilies(Global.gc).size > 1)
            menu.add(0, -1, 0, R.string.diagram)
        if (personId != Global.indi)
            menu.add(0, 0, 0, R.string.card)
        if (familyLabels[0] != null)
            menu.add(0, 1, 0, familyLabels[0])
        if (familyLabels[1] != null)
            menu.add(0, 2, 0, familyLabels[1])
        menu.add(0, 3, 0, R.string.new_relative)
        if (U.linkablePersons(person))
            menu.add(0, 4, 0, R.string.link_person)
        menu.add(0, 5, 0, R.string.modify)
        if (person.getParentFamilies(Global.gc).isNotEmpty() || person.getSpouseFamilies(Global.gc).isNotEmpty())
            menu.add(0, 6, 0, R.string.unlink)
        menu.add(0, 7, 0, R.string.delete)
        popup?.visibility = View.INVISIBLE
    }

    override fun onContextItemSelected(item: MenuItem): Boolean {
        if (item.groupId != 0) return false
        val relatives = arrayOf(getText(R.string.parent), getText(R.string.sibling), getText(R.string.partner), getText(R.string.child))
        val id = item.itemId
        if (id == -1) { 
            if (person.getParentFamilies(Global.gc).size > 2) 
                selectParentFamily(person)
            else completeSelect(person, if (Global.familyNum == 0) 1 else 0) 
        } else if (id == 0) { 
            Memory.setLeader(person)
            startActivity(Intent(context, ProfileActivity::class.java))
        } else if (id == 1) { 
            if (personId == Global.indi) { 
                Memory.setLeader(parentFam)
                startActivity(Intent(context, FamilyActivity::class.java))
            } else U.whichParentsToShow(context, person, 2)
        } else if (id == 2) { 
            U.whichSpousesToShow(context, person)
        } else if (id == 3) { 
            if (Global.settings.expert) {
                val dialog = NewRelativeDialog(person, parentFam, spouseFam, true, null)
                dialog.show(requireActivity().supportFragmentManager, null)
            } else {
                AlertDialog.Builder(context()).setItems(relatives) { _, selected ->
                    val intent = Intent(context, PersonEditorActivity::class.java)
                        .putExtra(Extra.PERSON_ID, personId)
                        .putExtra(Extra.RELATION, Relation.get(selected))
                    if (U.checkMultiMarriages(intent, context, null)) return@setItems
                    startActivity(intent)
                }.show()
            }
        } else if (id == 4) { 
            if (Global.settings.expert) {
                val dialog = NewRelativeDialog(person, parentFam, spouseFam, false, this@DiagramFragment)
                dialog.show(requireActivity().supportFragmentManager, null)
            } else {
                AlertDialog.Builder(context()).setItems(relatives) { _, selected ->
                    val intent = Intent(context, MainActivity::class.java)
                        .putExtra(Choice.PERSON, true)
                        .putExtra(Extra.PERSON_ID, personId)
                        .putExtra(Extra.RELATION, Relation.get(selected))
                    if (U.checkMultiMarriages(intent, context, this@DiagramFragment)) return@setItems
                    choosePersonLauncher.launch(intent)
                }.show()
            }
        } else if (id == 5) { 
            val intent = Intent(context, PersonEditorActivity::class.java)
            intent.putExtra(Extra.PERSON_ID, personId)
            startActivity(intent)
        } else if (id == 6) { 
            val modified = ArrayList<Family>()
            if (parentFam != null) {
                FamilyUtil.unlinkPerson(person, parentFam!!)
                modified.add(parentFam!!)
            }
            if (spouseFam != null) {
                FamilyUtil.unlinkPerson(person, spouseFam!!)
                FamilyUtil.updateSpouseRoles(spouseFam!!)
                modified.add(spouseFam!!)
            }
            val modifiedArray = modified.toTypedArray()
            U.deleteEmptyFamilies(context(), { refreshAll() }, false, *modifiedArray)
            ChangeUtil.updateChangeDate(person)
            TreeUtil.save(true, *modifiedArray)
            refreshAll()
        } else if (id == 7) { 
            confirmDelete(context()) {
                val families = person.delete()
                refreshAll()
                U.deleteEmptyFamilies(context, { refreshAll() }, false, *families)
            }
        } else return false
        return true
    }

    val choosePersonLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == AppCompatActivity.RESULT_OK) {
            val data = result.data
            if (data != null) {
                val relation = IntentCompat.getSerializableExtra(data, Extra.RELATION, Relation::class.java)
                if (relation != null) {
                    val modified = PersonEditorActivity.addRelative(
                        data.getStringExtra(Extra.PERSON_ID), 
                        data.getStringExtra(Extra.RELATIVE_ID),
                        data.getStringExtra(Extra.FAMILY_ID),
                        relation,
                        data.getStringExtra(Extra.DESTINATION)
                    )
                    TreeUtil.save(true, *modified)
                }
            }
        }
    }

    private fun generatePng() {
        binding.diagramWheel.root.visibility = View.VISIBLE
        printing = true
        for (i in 0 until box.childCount) {
            box.getChildAt(i).invalidate()
        }
        printing = false
        lifecycleScope.launch(Dispatchers.IO) {
            createBitmap(1F)
        }
    }

    private suspend fun createBitmap(scale: Float) {
        try {
            val bitmap = Bitmap.createBitmap((box.width * scale).toInt(), (box.height * scale).toInt(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            if (scale < 1) {
                val scaleMatrix = Matrix()
                scaleMatrix.setScale(scale, scale, 0F, 0F)
                canvas.setMatrix(scaleMatrix)
            }
            box.draw(canvas)
            val outputStream = FileOutputStream(File(context().cacheDir, "temp"))
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
            outputStream.flush()
            outputStream.close()
        } catch (exception: Exception) {
            generateFail(exception.localizedMessage)
            return
        } catch (error: Error) {
            if (error is OutOfMemoryError) createBitmap(scale * 0.99F)
            else generateFail(error.localizedMessage)
            return
        }
        FileUtil.openSaf(Global.settings.openTree, FileType.PNG, savePngLauncher)
    }

    private fun generatePdf() {
        binding.diagramWheel.root.visibility = View.VISIBLE
        printing = true
        for (i in 0 until box.childCount) {
            box.getChildAt(i).invalidate()
        }
        printing = false
        lifecycleScope.launch(Dispatchers.IO) {
            delay(50) 
            val document = PdfDocument()
            val pageInfo = PdfDocument.PageInfo.Builder(box.width, box.height, 1).create()
            val page = document.startPage(pageInfo)
            box.draw(page.canvas)
            document.finishPage(page)
            try {
                val outputStream = FileOutputStream(File(context().cacheDir, "temp"))
                document.writeTo(outputStream)
                outputStream.flush()
                outputStream.close()
            } catch (e: Exception) {
                generateFail(e.localizedMessage)
                return@launch
            }
            FileUtil.openSaf(Global.settings.openTree, FileType.PDF, savePdfLauncher)
        }
    }

    private suspend fun generateFail(message: String?) {
        withContext(Dispatchers.Main) {
            message?.let { Toast.makeText(context(), it, Toast.LENGTH_LONG).show() }
            binding.diagramWheel.root.visibility = View.GONE
        }
    }

    private val savePngLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finalizeExport(it, FileType.PNG)
    }

    private val savePdfLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finalizeExport(it, FileType.PDF)
    }

    private fun finalizeExport(result: ActivityResult, fileType: FileType) {
        if (result.resultCode == AppCompatActivity.RESULT_OK) {
            val uri = result.data?.data
            if (uri != null) {
                File(context().cacheDir, "temp").inputStream().use { input ->
                    context().contentResolver.openOutputStream(uri).use { output ->
                        if (output != null) {
                            input.copyTo(output)
                            val message = if (fileType == FileType.PNG) R.string.png_exported_ok else R.string.pdf_exported_ok
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } else Toast.makeText(context, R.string.cant_understand_uri, Toast.LENGTH_LONG).show()
        }
        binding.diagramWheel.root.visibility = View.GONE
    }
}
