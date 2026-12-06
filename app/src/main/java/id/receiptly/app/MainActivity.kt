package id.receiptly.app

import android.Manifest
import android.app.DatePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.core.view.doOnPreDraw
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import id.receiptly.app.data.*
import id.receiptly.app.domain.ReceiptLogic
import id.receiptly.app.domain.ReceiptOcrRows
import id.receiptly.app.ui.PriceRadarCoordinator
import id.receiptly.app.ui.ReceiptlyUi
import id.receiptly.app.ui.ReconciliationCoordinator
import id.receiptly.app.ui.ShoppingCoordinator
import id.receiptly.app.ui.SplitBillCoordinator
import id.receiptly.app.ui.ReceiptlyUi.addTo
import id.receiptly.app.ui.ReceiptlyUi.color
import id.receiptly.app.ui.ReceiptlyUi.column
import id.receiptly.app.ui.ReceiptlyUi.compactIconButton
import id.receiptly.app.ui.ReceiptlyUi.destructiveButton
import id.receiptly.app.ui.ReceiptlyUi.dividerLine
import id.receiptly.app.ui.ReceiptlyUi.dp
import id.receiptly.app.ui.ReceiptlyUi.eyebrowText
import id.receiptly.app.ui.ReceiptlyUi.formField
import id.receiptly.app.ui.ReceiptlyUi.headerIconButton
import id.receiptly.app.ui.ReceiptlyUi.horizontal
import id.receiptly.app.ui.ReceiptlyUi.iconTile
import id.receiptly.app.ui.ReceiptlyUi.labelText
import id.receiptly.app.ui.ReceiptlyUi.loadingBanner
import id.receiptly.app.ui.ReceiptlyUi.outlinedButton
import id.receiptly.app.ui.ReceiptlyUi.pillBadge
import id.receiptly.app.ui.ReceiptlyUi.primaryButton
import id.receiptly.app.ui.ReceiptlyUi.rippleSurface
import id.receiptly.app.ui.ReceiptlyUi.secondaryButton
import id.receiptly.app.ui.ReceiptlyUi.sectionHeading
import id.receiptly.app.ui.ReceiptlyUi.showPhotoDialog
import id.receiptly.app.ui.ReceiptlyUi.showRawTextDialog
import id.receiptly.app.ui.ReceiptlyUi.statusBanner
import id.receiptly.app.ui.ReceiptlyUi.surfaceCard
import id.receiptly.app.ui.ReceiptlyUi.surfaceDrawable
import id.receiptly.app.ui.ReceiptlyUi.tappableCard
import id.receiptly.app.ui.ReceiptlyUi.textActionButton
import id.receiptly.app.ui.ReceiptlyUi.tinted
import id.receiptly.app.ui.ReceiptlyUi.wordmarkView
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private lateinit var header: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var nav: com.google.android.material.bottomnavigation.BottomNavigationView
    private lateinit var navBar: View
    private var systemBars=androidx.core.graphics.Insets.NONE
    private var imeBottom=0
    private val io=Executors.newSingleThreadExecutor()
    private var ws:Workspace?=null
    private var data:Workspace.Data?=null
    private var auth:FirebaseAuth?=null
    private var authListener:FirebaseAuth.AuthStateListener?=null
    private var preview=false
    private var busy=false
    private var page="home"
    private var parentTab=R.id.nav_home
    private var captureFile:File?=null
    private val mediaRequests = WorkspaceMediaRequests()
    private var workspaceLoading = false
    private var pendingMediaResult: (() -> Unit)? = null
    private var scanBusy=false
    private var draftPhoto:File?=null
    private var previewPhoto:File?=null
    private var cameraSourceFromCamera=true
    private var cameraProvider:ProcessCameraProvider?=null
    private var activeCamera:Camera?=null
    private var imageCapture:ImageCapture?=null
    private var flashMode=ImageCapture.FLASH_MODE_AUTO
    private var ocrToken=0
    private var activeRecognizer:TextRecognizer?=null
    private var archiveQuery=""
    private var archiveFilter=""
    private var archiveSort="newest"
    private var reviewDirty=false
    private var reviewDraftSnapshotProvider:(()->String)?=null
    private var workspaceScreenDuringLoad: Bundle? = null
    private lateinit var splitCoordinator:SplitBillCoordinator
    private lateinit var shoppingCoordinator:ShoppingCoordinator
    private lateinit var reconciliationCoordinator:ReconciliationCoordinator
    private lateinit var priceRadarCoordinator:PriceRadarCoordinator
    private var generation=0
    private var authMode="login"
    private var authDraftEmail=""
    private var authError:String?=null
    private var authSuccess:String?=null
    private var reopenProfile=false
    private val categories=listOf("Makanan & minuman","Belanja","Transportasi","Kesehatan","Pendidikan","Elektronik","Hiburan","Tagihan","Lainnya")
    private val cameraPermissionLauncher=registerForActivityResult(ActivityResultContracts.RequestPermission()){ granted ->
        if (mediaRequests.consume(WorkspaceMediaAction.PERMISSION, ws?.owner)) {
            onMediaResult { openCameraScanner(permissionDenied = !granted) }
        }
    }
    private val pick=registerForActivityResult(ActivityResultContracts.OpenDocument()){ uri ->
        if (mediaRequests.consume(WorkspaceMediaAction.GALLERY, ws?.owner)) {
            onMediaResult {
                if (uri != null) importImage(uri)
                else if (page == "camera") openCameraScanner(permissionDenied = !hasCameraPermission())
            }
        }
    }
    private val take=registerForActivityResult(ActivityResultContracts.TakePicture()){ ok ->
        val accepts = mediaRequests.consume(WorkspaceMediaAction.CAPTURE, ws?.owner)
        val file = captureFile
        captureFile = null
        if (ok && file != null && accepts) {
            onMediaResult { normalizeCapturedFile(file, fromCamera = true) }
        } else {
            file?.delete()
        }
    }

    private fun onMediaResult(action: () -> Unit) {
        if (workspaceLoading) pendingMediaResult = action else action()
    }

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState:Bundle?) {
        AppCompatDelegate.setDefaultNightMode(getSharedPreferences("appearance",MODE_PRIVATE).getInt("mode",AppCompatDelegate.MODE_NIGHT_YES))
        super.onCreate(savedInstanceState);
        enableEdgeToEdge();
        setContentView(R.layout.activity_main)
        header=findViewById(R.id.header);
        content=findViewById(R.id.content);
        nav=findViewById(R.id.nav)
        navBar=findViewById(R.id.nav_container)
        nav.findViewById<View>(R.id.nav_scan)?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        splitCoordinator=SplitBillCoordinator(
            activity=this,
            dataProvider={data},
            ownerProvider={ws?.owner},
            isBusy={busy||scanBusy},
            frameProvider={title,subtitle,subpage,onBack->frame(title,subtitle,subpage,false,onBack)},
            mutate={action,next,onError->mutate(action,next,onError)},
            setPage={page=it},
            showTab={showTab()},
            switchToSplitTab={
                parentTab=R.id.nav_split
                nav.menu.findItem(R.id.nav_split)?.isChecked=true
            },
            openReceiptDetail={receiptDetail(it)},
            openReceiptEditor={r->receiptEditor(r)},
            openScanMenu={scanMenu()},
            formatMoney={money(it)},
            showMessage={message(it)}
        )
        reconciliationCoordinator=ReconciliationCoordinator(
            activity=this,
            dataProvider={data},
            ownerProvider={ws?.owner},
            isBusy={busy||scanBusy},
            frameProvider={title,subtitle,subpage,onBack->frame(title,subtitle,subpage,false,onBack)},
            workAction={action,onSuccess,onFailure->mutateWithResult(action,onSuccess,onFailure)},
            setPage={page=it},
            openBasketDetail={shoppingCoordinator.basketDetail(it)},
            openReceiptDetail={receiptDetail(it)},
            openReactivateBasket={basket->
                val updated=Basket().apply{
                    id=basket.id
                    owner=basket.owner
                    name=basket.name
                    archived=false
                    created=basket.created
                    matches=basket.matches
                }
                mutate({it.dao.updateBasket(updated)},{
                    shoppingCoordinator.basketDetail(updated.id)
                    reconciliationCoordinator.openReceiptPickerForBasket(updated)
                })
            },
            formatMoney={money(it)},
            showMessage={message(it)}
        )
        priceRadarCoordinator=PriceRadarCoordinator(
            activity=this,
            dataProvider={data},
            ownerProvider={ws?.owner},
            isBusy={busy||scanBusy},
            frameProvider={title,subtitle,subpage,onBack->frame(title,subtitle,subpage,false,onBack)},
            workAction={action,onSuccess,onFailure->mutateWithResult(action,onSuccess,onFailure)},
            setPage={page=it},
            openShoppingHome={
                parentTab=R.id.nav_shopping
                nav.menu.findItem(R.id.nav_shopping)?.isChecked=true
                shoppingCoordinator.renderShoppingHome()
            },
            openReceiptDetail={receiptDetail(it)},
            openScanMenu={scanMenu()},
            openItemEditorWithHistory={basket,entry->
                parentTab=R.id.nav_shopping
                nav.menu.findItem(R.id.nav_shopping)?.isChecked=true
                shoppingCoordinator.openItemEditor(basket,existing=null,history=entry)
            },
            openCreateListScreen={
                parentTab=R.id.nav_shopping
                nav.menu.findItem(R.id.nav_shopping)?.isChecked=true
                shoppingCoordinator.openListEditor(existing=null,returnToDetail=false)
            },
            formatMoney={money(it)},
            showMessage={message(it)}
        )
        shoppingCoordinator=ShoppingCoordinator(
            activity=this,
            dataProvider={data},
            ownerProvider={ws?.owner},
            isBusy={busy||scanBusy},
            frameProvider={title,subtitle,subpage,onBack->frame(title,subtitle,subpage,false,onBack)},
            mutate={action,next,onError->mutate(action,next,onError)},
            workAction={action,onSuccess,onFailure->mutateWithResult(action,onSuccess,onFailure)},
            persistItemCheck={snapshot,onError->persistBasketItemSilent(snapshot,onError)},
            setPage={page=it},
            showTab={showTab()},
            switchToShoppingTab={
                parentTab=R.id.nav_shopping
                nav.menu.findItem(R.id.nav_shopping)?.isChecked=true
            },
            openPriceRadar={priceRadar()},
            openReceiptPickerForBasket={basket->reconciliationCoordinator.openReceiptPickerForBasket(basket)},
            openReceiptDetail={receiptDetail(it)},
            formatMoney={money(it)},
            showMessage={message(it)}
        )
        findViewById<View>(R.id.nav_scan_fab).setOnClickListener { if(ws!=null && !busy && !scanBusy) scanMenu() }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)){_,i->
            systemBars=i.getInsets(WindowInsetsCompat.Type.systemBars());
            imeBottom=i.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            applyInsets();
            i}
        nav.setOnItemSelectedListener{ item -> if(ws==null||busy||scanBusy) false else when(item.itemId){R.id.nav_scan->{scanMenu();
                    false};
                else->{parentTab=item.itemId;
                    showTab();
                    true}} }
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){override fun handleOnBackPressed(){
                if(page=="ocr" && scanBusy){cancelOcr();return}
                if(busy||scanBusy)return;
                if(ws!=null && page!="home"){if(page in listOf("archive","shopping","split")){parentTab=R.id.nav_home;
                        nav.selectedItemId=parentTab;
                        showTab()}else leavePage()}else if(ws==null && page=="auth" && authMode!="login"){authError=null;
                    authSuccess=null;
                    login("login")}else{isEnabled=false;
                    onBackPressedDispatcher.onBackPressed();
                    isEnabled=true}}})
        authMode=savedInstanceState?.getString("authMode")?:"login"
        authDraftEmail=savedInstanceState?.getString("authDraftEmail").orEmpty()
        if(!BuildConfig.DEBUG){getSharedPreferences("preview",MODE_PRIVATE).edit().putBoolean("active",false).apply()}
        auth=runCatching{if(FirebaseApp.getApps(this).isNotEmpty())FirebaseAuth.getInstance() else null}.getOrNull()
        val current = auth?.currentUser
        val local = current == null && BuildConfig.DEBUG &&
            getSharedPreferences("preview", MODE_PRIVATE).getBoolean("active", false)
        val owner = current?.uid ?: "local-preview".takeIf { local }
        val workspaceState = savedInstanceState?.takeIf { matchesWorkspaceOwner(it.getString("workspaceOwner"), owner) }
        reopenProfile=workspaceState?.getBoolean("reopenProfile",false)?:false
        archiveQuery=workspaceState?.getString("archiveQuery").orEmpty()
        archiveFilter=workspaceState?.getString("archiveFilter")?:getString(R.string.archive_filter_all)
        archiveSort=workspaceState?.getString("archiveSort")?:"newest"
        val savedTab=workspaceState?.getInt("parentTab",R.id.nav_home)?:R.id.nav_home
        cameraSourceFromCamera=workspaceState?.getBoolean("cameraSourceFromCamera",true)?:true
        val workspaceScreen = workspaceState?.getBundle("workspaceScreen") ?: workspaceState
        mediaRequests.restore(
            savedInstanceState?.getString("pendingMediaAction"),
            workspaceState?.getString("pendingMediaOwner")
        )
        captureFile=workspaceState?.getString("captureFile")?.let(::File)
        if (owner != null) open(owner, local, savedTab, workspaceScreen) else login(authMode)
        authListener=FirebaseAuth.AuthStateListener { updated ->
            if (isFinishing || isDestroyed || preview) return@AuthStateListener
            val uid = updated.currentUser?.uid
            if (ws?.owner == uid) return@AuthStateListener
            if (uid != null) {
                authDraftEmail = ""
                authError = null
                authSuccess = null
                open(uid, false)
            } else {
                closeWorkspace()
                login()
            }
        }
        authListener?.let{auth?.addAuthStateListener(it)}
    }
    override fun onResume(){
        super.onResume()
        if(page=="camera" && ws!=null && activeCamera==null && !busy && !scanBusy &&
            ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED){
            openCameraScanner(permissionDenied=false)
        }
    }
    override fun onSaveInstanceState(out:Bundle){
        out.putString("workspaceOwner", ws?.owner)
        out.putString("pendingMediaAction", mediaRequests.action?.name)
        out.putString("pendingMediaOwner", mediaRequests.owner)
        out.putString("captureFile",captureFile?.absolutePath)
        out.putBoolean("cameraSourceFromCamera",cameraSourceFromCamera)
        out.putString("archiveQuery",archiveQuery)
        out.putString("archiveFilter",archiveFilter)
        out.putString("archiveSort",archiveSort)
        out.putInt("parentTab",parentTab)
        // A second recreation can arrive before the workspace has restored its screen.
        val workspaceScreen = workspaceScreenDuringLoad ?: Bundle().apply {
            putBoolean("cameraPage", page == "camera")
            putString("previewPhotoPath", previewPhoto?.absolutePath)
            if (page == "review") {
                putString("reviewDraftJson", reviewDraftSnapshotProvider?.invoke())
            }
            splitCoordinator.saveInstanceState(this, page)
            shoppingCoordinator.saveInstanceState(this, page)
            reconciliationCoordinator.saveInstanceState(this, page)
            priceRadarCoordinator.saveInstanceState(this, page)
        }
        out.putBundle("workspaceScreen", workspaceScreen)
        out.putString("authMode",authMode)
        out.putString("authDraftEmail",authDraftEmail)
        out.putBoolean("reopenProfile",reopenProfile)
        super.onSaveInstanceState(out)
    }
    override fun onDestroy(){
        stopCamera()
        runCatching{activeRecognizer?.close()}
        activeRecognizer=null
        authListener?.let{auth?.removeAuthStateListener(it)}
        val old=ws
        ws=null
        generation++
        io.execute{old?.db?.close()}
        io.shutdown()
        super.onDestroy()
    }
    private fun closeWorkspace(){
        stopCamera()
        runCatching{activeRecognizer?.close()}
        activeRecognizer=null
        draftPhoto?.delete()
        draftPhoto=null
        previewPhoto?.delete()
        previewPhoto=null
        reviewDraftSnapshotProvider=null
        reviewDirty=false
        splitCoordinator.clearDraft()
        shoppingCoordinator.clearAll()
        reconciliationCoordinator.clearDraft()
        priceRadarCoordinator.clearAll()
        val old=ws
        if (old != null) {
            captureFile?.delete()
            captureFile = null
            mediaRequests.invalidate()
            archiveQuery = ""
            archiveFilter = getString(R.string.archive_filter_all)
            archiveSort = "newest"
        }
        workspaceLoading = false
        workspaceScreenDuringLoad = null
        pendingMediaResult = null
        ws=null
        data=null
        generation++
        ocrToken++
        busy=false
        scanBusy=false
        preview=false
        getSharedPreferences("preview",MODE_PRIVATE).edit().putBoolean("active",false).apply()
        if(old!=null)io.execute{old.db.close()}
    }
    private fun open(
        owner: String,
        local: Boolean,
        initialTab: Int = R.id.nav_home,
        restoredScreen: Bundle? = null
    ) {
        if(local && !BuildConfig.DEBUG){login();return}
        val preservedDraft = restoredScreen?.getString("reviewDraftJson")
        val preservedPreview = restoredScreen?.getString("previewPhotoPath")?.let(::File)?.takeIf { it.isFile }
        val preservedSplitDraft = restoredScreen?.getString("splitDraftJson")
        val preservedBillId = restoredScreen?.getString("activeBillId")
        val preservedShoppingState = restoredScreen?.getString("shoppingStateJson")
        val preservedMatchState = restoredScreen?.getString("matchStateJson")
        val preservedPriceRadarState = restoredScreen?.getString("priceRadarStateJson")
        closeWorkspace()
        workspaceScreenDuringLoad = restoredScreen
        preview=local
        getSharedPreferences("preview",MODE_PRIVATE).edit().putBoolean("active",local).apply()
        ws=Workspace(this,owner)
        parentTab=initialTab
        nav.menu.findItem(parentTab)?.isChecked = true
        page = "loading"
        frame(getString(R.string.app_name), authPage = true).also {
            loadingBanner(it, getString(R.string.workspace_loading), 10)
        }
        workspaceLoading = true
        io.execute{
            val keep=mutableListOf<File?>()
            keep.add(captureFile)
            keep.add(preservedPreview)
            preservedDraft?.let{json->
                runCatching{JSONObject(json).optString("photoPath")}.getOrNull()?.takeIf{it.isNotBlank()}?.let{keep.add(File(it))}
            }
            ReceiptImages.cleanupCaptureDir(cacheDir,keep,minAgeMs=if(preservedDraft==null && preservedPreview==null)0L else 30*60*1000L)
        }
        work({ it.load() }, { loaded ->
            data = loaded
            workspaceLoading = false
            workspaceScreenDuringLoad = null
            if(reopenProfile){reopenProfile=false;profile()}
            else if(preservedDraft!=null){restoreReviewDraft(preservedDraft)}
            else if(preservedSplitDraft!=null && splitCoordinator.restoreDraft(preservedSplitDraft)){}
            else if(preservedBillId!=null && data?.bills?.any{it.id==preservedBillId}==true){splitCoordinator.billDetail(preservedBillId)}
            else if(preservedMatchState!=null && reconciliationCoordinator.restoreState(preservedMatchState)){}
            else if(preservedPriceRadarState!=null && priceRadarCoordinator.restoreState(preservedPriceRadarState)){}
            else if(preservedShoppingState!=null && shoppingCoordinator.restoreState(preservedShoppingState)){}
            else if(preservedPreview!=null && preservedPreview.isFile){previewImage(preservedPreview,cameraSourceFromCamera)}
            else if (restoredScreen?.getBoolean("cameraPage") == true) openCameraScanner(permissionDenied = !hasCameraPermission())
            else showTab()
            val mediaResult = pendingMediaResult
            pendingMediaResult = null
            mediaResult?.invoke()
        }, onError = {
            workspaceLoading = false
            pendingMediaResult = null
            frame(getString(R.string.app_name), authPage = true).also {
                note(it, getString(R.string.ui_text_185))
                add(it, primaryButton(getString(R.string.workspace_retry), R.color.gold) {
                    open(owner, local, initialTab, restoredScreen)
                })
            }
        })
    }
    private fun load(next:()->Unit){work({it.load()},{d->data=d;
            next()})}
    private fun <T> work(action:(Workspace)->T, done:(T)->Unit, onError:()->Unit={}, errorMessage:String?=null){val current=ws?:return;
        if(busy)return;
        val token=generation;
        busy=true;
        io.execute{val result=runCatching{action(current)};
            runOnUiThread{if(isDestroyed||ws!==current||token!=generation)return@runOnUiThread;
                busy=false;
                result.onSuccess(done).onFailure{onError();message(errorMessage?:getString(R.string.ui_text_185))}}}}
    private fun mutate(action:(Workspace)->Unit,next:()->Unit={showTab()},onError:()->Unit={}){work({action(it);
            it.load()},{data=it;
            next()},onError)}
    private fun mutateWithResult(action:(Workspace)->Any,onSuccess:()->Unit,onFailure:(Throwable)->Unit){
        val current=ws?:return
        if(busy)return
        val token=generation
        busy=true
        io.execute{
            val result=runCatching{
                action(current)
                current.load()
            }
            val refreshedOnError=if(result.isFailure) runCatching{current.load()}.getOrNull() else null
            runOnUiThread{
                if(isDestroyed||ws!==current||token!=generation)return@runOnUiThread
                busy=false
                result.onSuccess{
                    data=it
                    onSuccess()
                }.onFailure{err->
                    if(refreshedOnError!=null) data=refreshedOnError
                    onFailure(err)
                }
            }
        }
    }
    private fun persistBasketItemSilent(snapshot:BasketItem,onError:()->Unit){
        val current=ws?:return
        val token=generation
        io.execute{
            val result=runCatching{
                val updated=current.dao.updateBasketItemChecked(current.owner,snapshot.id,snapshot.checked)
                require(updated>0)
            }
            runOnUiThread{
                if(isDestroyed||ws!==current||token!=generation)return@runOnUiThread
                result.onFailure{
                    onError()
                    message(getString(R.string.ui_text_185))
                }
            }
        }
    }
    private fun dp(n:Int)=(this as android.content.Context).dp(n)
    private fun c(id:Int)=color(id)
    private fun tinted(id:Int,alpha:Int)=(this as android.content.Context).tinted(id,alpha)
    /** Primary navigation (bar + central scan action) share one container, so visibility and insets are decided in one place. */
    private fun setPrimaryNav(show:Boolean){navBar.visibility=if(show)View.VISIBLE else View.GONE;
        applyInsets()}
    private fun applyInsets(){val keyboard=imeBottom>0
        findViewById<View>(R.id.main).setPadding(systemBars.left,systemBars.top,systemBars.right,imeBottom);
        val bottom=if(keyboard)0 else systemBars.bottom
        navBar.setPadding(0,0,0,bottom);
        content.setPadding(0,0,0,if(navBar.visibility==View.VISIBLE)0 else bottom)}
    private fun goTab(id:Int){if(!busy&&!scanBusy)nav.selectedItemId=id}
    private fun pressed(color:Int?,radius:Int,stroke:Int?=null,inset:Int=0,rippleBase:Int=R.color.text):Drawable=rippleSurface(color,radius,stroke,inset,rippleBase)
    private fun devBadge()=pillBadge(getString(R.string.dev_badge),R.color.accent_gold,R.color.gold,getString(R.string.ui_text_182))
    private fun tile(icon:Int,tint:Int,fill:Int,size:Int=36,iconSize:Int=20)=iconTile(icon,tint,fill,size,iconSize)
    private fun tappable(radius:Int=20,onClick:()->Unit)=tappableCard(radius,onClick=onClick)
    private fun bg(color:Int,radius:Int=18,stroke:Int?=null)=surfaceDrawable(color,radius,stroke)
    private fun label(s:String,size:Int=14,bold:Boolean=false,color:Int=R.color.text)=labelText(s,size,bold,color)
    private fun column()=(this as android.content.Context).column()
    private fun horizontal()=(this as android.content.Context).horizontal()
    private fun add(box:LinearLayout,v:View,gap:Int=10)=addTo(box,v,gap)
    private fun card(box:LinearLayout,color:Int=R.color.card,block:(LinearLayout)->Unit):LinearLayout=surfaceCard(box,color,if(color==R.color.card)R.color.outline else null,block=block)
    private fun button(s:String,color:Int=R.color.gold,action:()->Unit)=primaryButton(s,color){if(!busy&&!scanBusy)action()}
    private fun pair(box:LinearLayout,a:View,b:View){val row=horizontal();
        row.addView(a,LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=dp(6)});
        row.addView(b,LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(6)});
        add(box,row)}
    private fun field(box:LinearLayout,hint:String,value:String="",type:Int=InputType.TYPE_CLASS_TEXT):TextInputEditText=formField(box,hint,value,type,boxBgColorRes=R.color.card,gapDp=10).edit
    private fun fieldText(e:EditText)=e.text.toString().trim()
    private fun section(box:LinearLayout,s:String){add(box,sectionHeading(s),8)}
    private fun note(box:LinearLayout,s:String){add(box,label(s,13,false,R.color.muted),10)}
    private fun empty(box:LinearLayout,title:String,desc:String,action:String?=null,color:Int=R.color.gold,onClick:()->Unit={}){card(box){it.gravity=Gravity.CENTER_HORIZONTAL;
            add(it,label(getString(R.string.ui_text_184),36,true,color));
            add(it,label(title,20,true));
            note(it,desc);
            if(action!=null)add(it,button(action,color,onClick))}}
    private fun money(v:Long)="Rp"+NumberFormat.getIntegerInstance(Locale("id","ID")).format(v)
    private fun qty(v:Long)=java.math.BigDecimal.valueOf(v,3).stripTrailingZeros().toPlainString()
    private fun message(s:String){Toast.makeText(this,s,Toast.LENGTH_LONG).show()}
    private fun confirm(title:String,desc:String,action:()->Unit){MaterialAlertDialogBuilder(this).setTitle(title).setMessage(desc).setNegativeButton(getString(R.string.ui_text_183),null).setPositiveButton(getString(R.string.ui_text_94)){_,_->action()}.show()}
    private fun frame(title:String,subtitle:String="",subpage:Boolean=false,authPage:Boolean=false,onBack:(()->Unit)?=null):LinearLayout{
        stopCamera()
        header.visibility=View.VISIBLE
        header.removeAllViews();
        content.removeAllViews();
        setPrimaryNav(!(authPage||subpage))
        val top=horizontal();
        if(subpage || onBack!=null){val back=headerIconButton(R.drawable.ic_back,getString(R.string.action_back)){if(!busy&&!scanBusy){if(onBack!=null)onBack() else leavePage()}};
            top.addView(back,LinearLayout.LayoutParams(dp(48),dp(48)).apply{marginEnd=dp(12)})}
        val titles=column();
        val isBrand = title == getString(R.string.ui_text_164)
        if (isBrand) {
            val tv = wordmarkView(title, if (authPage) 26f else 24f)
            if (preview && !authPage && !subpage) {
                val brandRow = horizontal()
                brandRow.addView(tv)
                brandRow.addView(devBadge(), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
                titles.addView(brandRow)
            } else titles.addView(tv)
        } else {
            titles.addView(label(title,if(authPage)28 else 24,true).apply{letterSpacing=-0.02f});
        }
        if(subtitle.isNotBlank())titles.addView(label(subtitle,12,false,R.color.muted));
        top.addView(titles,LinearLayout.LayoutParams(0,-2,1f))
        if(!authPage&&!subpage){val profileButton=headerIconButton(R.drawable.ic_profile,getString(R.string.action_profile)){if(!busy)profile()};
            top.addView(profileButton,LinearLayout.LayoutParams(dp(48),dp(48)))};
        header.addView(top)
        if(preview&&!authPage&&!(isBrand&&!subpage))header.addView(label(getString(R.string.ui_text_182),10,true,R.color.muted).apply{ isAllCaps = true; letterSpacing = 0.05f })
        val scroll=layoutInflater.inflate(R.layout.screen_scroll,content,false);
        content.addView(scroll);
        return scroll.findViewById(R.id.body)
    }
    private fun leavePage(){
        if(page=="camera"){stopCamera();showTab();return}
        if(page=="preview"){cancelPreview();return}
        if(page=="ocr"){cancelOcr();return}
        if(page=="splitSetup"){splitCoordinator.handleBackFromSetup();return}
        if(page in setOf("splitItems","splitCustom","splitDraft")){splitCoordinator.handleBackFromSubstep(page);return}
        if(page=="bill"){parentTab=R.id.nav_split;nav.menu.findItem(R.id.nav_split)?.isChecked=true;showTab();return}
        if(page=="basket"){shoppingCoordinator.handleBackFromBasketDetail();return}
        if(page=="basketEdit"){shoppingCoordinator.handleBackFromListEditor();return}
        if(page=="basketItem"){shoppingCoordinator.handleBackFromItemEditor();return}
        if(page=="basketHistory"){shoppingCoordinator.handleBackFromHistoryPicker();return}
        if(page=="match"){reconciliationCoordinator.handleBack();return}
        if(page=="priceDetail"){priceRadarCoordinator.handleBackFromDetail();return}
        if(page=="price"){priceRadarCoordinator.handleBackFromList();return}
        if(page=="review" && !reviewDirty){
            showTab()
            return
        }
        if(page=="review"){
            MaterialAlertDialogBuilder(this).setTitle(getString(R.string.ui_text_181)).setMessage(getString(R.string.ui_text_180)).setNegativeButton(getString(R.string.ui_text_179),null).setPositiveButton(getString(R.string.ui_text_178)){_,_->showTab()}.show()
        }else showTab()
    }
    private fun showTab(){
        stopCamera()
        draftPhoto?.delete()
        draftPhoto=null
        previewPhoto?.delete()
        previewPhoto=null
        reviewDraftSnapshotProvider=null
        reviewDirty=false
        splitCoordinator.clearDraft()
        shoppingCoordinator.clearDraftsOnly()
        reconciliationCoordinator.clearDraft()
        priceRadarCoordinator.clearAll()
        if(ws==null){login(authMode);
            return};
        when(parentTab){R.id.nav_archive->archive();
            R.id.nav_shopping->shopping();
            R.id.nav_split->bills();
            else->home()}}
    private fun mapAuthError(e:Exception?):String=when(e){
        is FirebaseNetworkException -> getString(R.string.auth_err_network)
        is FirebaseTooManyRequestsException -> getString(R.string.auth_err_too_many_requests)
        is FirebaseAuthException -> when(e.errorCode){
            "ERROR_INVALID_EMAIL" -> getString(R.string.auth_error_email_invalid)
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL", "ERROR_USER_NOT_FOUND" -> getString(R.string.auth_err_invalid_credentials)
            "ERROR_USER_DISABLED" -> getString(R.string.auth_err_user_disabled)
            "ERROR_EMAIL_ALREADY_IN_USE" -> getString(R.string.auth_err_email_in_use)
            "ERROR_WEAK_PASSWORD" -> getString(R.string.auth_err_weak_password)
            "ERROR_TOO_MANY_REQUESTS" -> getString(R.string.auth_err_too_many_requests)
            else -> getString(R.string.auth_err_generic)
        }
        else -> getString(R.string.auth_err_generic)
    }
    private fun login(mode:String="login"){
        authMode=mode
        page="auth"
        val isSubAuth=mode!="login"
        val body=frame(
            getString(R.string.ui_text_164),
            getString(R.string.ui_text_163),
            authPage=true,
            onBack=if(isSubAuth){{authError=null; authSuccess=null; login("login")}} else null
        )
        if(!isSubAuth){
            surfaceCard(body,R.color.surface,R.color.outline,22,16,14,14){hero->
                val row=horizontal()
                val textCol=column()
                textCol.addView(eyebrowText(getString(R.string.auth_eyebrow),R.color.accent_gold))
                textCol.addView(label(getString(R.string.auth_hero_title),18,true).apply{letterSpacing=-0.02f})
                textCol.addView(label(getString(R.string.auth_hero_desc),12,false,R.color.muted))
                row.addView(textCol,LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=dp(12)})
                row.addView(ImageView(this).apply{
                    setImageResource(R.drawable.ic_auth_hero)
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },LinearLayout.LayoutParams(dp(84),dp(84)))
                hero.addView(row)
            }
        }
        val titleText=when(mode){
            "register" -> getString(R.string.auth_register_title)
            "reset" -> getString(R.string.auth_reset_title)
            else -> getString(R.string.auth_login_title)
        }
        val subtitleText=when(mode){
            "register" -> getString(R.string.auth_register_subtitle)
            "reset" -> getString(R.string.auth_reset_subtitle)
            else -> getString(R.string.auth_login_subtitle)
        }
        add(body,label(titleText,22,true).apply{letterSpacing=-0.02f},2)
        add(body,label(subtitleText,13,false,R.color.muted),12)
        val a=auth
        if(a==null){
            statusBanner(
                body,
                R.drawable.ic_warning,
                R.color.accent_gold,
                R.color.gold,
                getString(R.string.auth_firebase_missing_title),
                getString(R.string.auth_firebase_missing_desc)
            )
        }
        authError?.let{err->
            statusBanner(body,R.drawable.ic_warning,R.color.accent_coral,R.color.coral,getString(R.string.auth_request_failed),err)
        }
        authSuccess?.let{ok->
            statusBanner(body,R.drawable.ic_check,R.color.accent_mint,R.color.mint,getString(R.string.auth_reset_sent_title),ok)
        }
        var submitAction:()->Unit={}
        val emailField=formField(
            body,
            getString(R.string.auth_email_hint),
            authDraftEmail,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            imeOptions=if(mode=="reset")EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT,
            autofillHint=View.AUTOFILL_HINT_EMAIL_ADDRESS,
            gapDp=if(mode=="reset")12 else 10,
            onImeDone=if(mode=="reset"){{submitAction()}} else null
        )
        val passwordField=if(mode!="reset") formField(
            body,
            getString(R.string.auth_password_hint),
            "",
            isPassword=true,
            helperText=if(mode=="register")getString(R.string.auth_password_helper) else null,
            imeOptions=if(mode=="register")EditorInfo.IME_ACTION_NEXT else EditorInfo.IME_ACTION_DONE,
            autofillHint=View.AUTOFILL_HINT_PASSWORD,
            gapDp=if(mode=="login")2 else 10,
            onImeDone=if(mode=="login"){{submitAction()}} else null
        ) else null
        val confirmField=if(mode=="register") formField(
            body,
            getString(R.string.auth_confirm_password_hint),
            "",
            isPassword=true,
            imeOptions=EditorInfo.IME_ACTION_DONE,
            autofillHint=View.AUTOFILL_HINT_PASSWORD,
            gapDp=12,
            onImeDone={submitAction()}
        ) else null
        val authFields=listOfNotNull(emailField,passwordField,confirmField)
        val authScroll=body.parent as ScrollView
        fun revealFocusedAuthField(){
            authScroll.doOnPreDraw {
                if(imeBottom>0){
                    val field=authFields.firstOrNull{it.edit.hasFocus()}?.layout ?: return@doOnPreDraw
                    // The enclosing field includes the label and any validation message.
                    field.requestRectangleOnScreen(android.graphics.Rect(0,0,field.width,field.height),true)
                }
            }
        }
        authScroll.addOnLayoutChangeListener{_,_,top,_,bottom,_,oldTop,_,oldBottom->
            if(bottom-top!=oldBottom-oldTop && imeBottom>0)revealFocusedAuthField()
        }
        authFields.forEach{field->
            val previousFocusListener=field.edit.onFocusChangeListener
            field.edit.setOnFocusChangeListener{view,focused->
                previousFocusListener?.onFocusChange(view,focused)
                if(focused)revealFocusedAuthField()
            }
        }
        val secondaryActions=mutableListOf<View>()
        if(mode=="login"){
            val forgotRow=horizontal().apply{gravity=Gravity.END}
            val forgotBtn=textActionButton(getString(R.string.auth_forgot_password),R.color.accent_gold){
                if(!busy){
                    authDraftEmail=emailField.text()
                    authError=null
                    authSuccess=null
                    login("reset")
                }
            }
            forgotRow.addView(forgotBtn)
            secondaryActions.add(forgotBtn)
            add(body,forgotRow,8)
        }
        val loadingBox=column().apply{visibility=View.GONE}
        loadingBanner(loadingBox,getString(R.string.auth_loading),10)
        add(body,loadingBox,0)
        val submitLabel=when(mode){
            "register" -> getString(R.string.auth_register_cta)
            "reset" -> getString(R.string.auth_reset_cta)
            else -> getString(R.string.auth_login_cta)
        }
        lateinit var submitBtn:MaterialButton
        submitAction={
            if(!busy){
                authDraftEmail=emailField.text()
                var valid=true
                val e=emailField.text()
                val p=passwordField?.rawText().orEmpty()
                val cp=confirmField?.rawText().orEmpty()
                if(e.isBlank()){
                    emailField.setError(getString(R.string.auth_error_email_empty))
                    valid=false
                }else if(!android.util.Patterns.EMAIL_ADDRESS.matcher(e).matches()){
                    emailField.setError(getString(R.string.auth_error_email_invalid))
                    valid=false
                }
                if(mode!="reset"){
                    if(p.isEmpty()){
                        passwordField?.setError(getString(R.string.auth_error_password_empty))
                        valid=false
                    }else if(p.length<6){
                        passwordField?.setError(getString(R.string.auth_error_password_short))
                        valid=false
                    }
                }
                if(mode=="register"){
                    if(cp.isEmpty()){
                        confirmField?.setError(getString(R.string.auth_error_confirm_empty))
                        valid=false
                    }else if(cp!=p){
                        confirmField?.setError(getString(R.string.auth_error_confirm_mismatch))
                        valid=false
                    }
                }
                if(!valid)revealFocusedAuthField()
                if(valid){
                    if(a==null){
                        message(getString(R.string.ui_text_172))
                    }else{
                        val token=generation
                        busy=true
                        authError=null
                        authSuccess=null
                        emailField.setInteractive(false)
                        passwordField?.setInteractive(false)
                        confirmField?.setInteractive(false)
                        submitBtn.isEnabled=false
                        submitBtn.text=getString(R.string.auth_loading)
                        secondaryActions.forEach{it.isEnabled=false}
                        loadingBox.visibility=View.VISIBLE
                        val task=when(mode){
                            "register" -> a.createUserWithEmailAndPassword(e,p)
                            "reset" -> a.sendPasswordResetEmail(e)
                            else -> a.signInWithEmailAndPassword(e,p)
                        }
                        task.addOnCompleteListener(this){t->
                            if(isDestroyed||isFinishing||token!=generation||page!="auth") return@addOnCompleteListener
                            busy=false
                            if(t.isSuccessful){
                                if(mode=="reset"){
                                    authSuccess=getString(R.string.auth_reset_sent_desc)
                                    authError=null
                                    login("reset")
                                }else{
                                    val user=a.currentUser
                                    if(user!=null){
                                        authDraftEmail=""
                                        authError=null
                                        authSuccess=null
                                        open(user.uid,false)
                                    }else{
                                        authError=getString(R.string.auth_err_generic)
                                        login(mode)
                                    }
                                }
                            }else if(mode=="reset" && t.exception is FirebaseAuthInvalidUserException){
                                authSuccess=getString(R.string.auth_reset_sent_desc)
                                authError=null
                                login("reset")
                            }else{
                                authError=mapAuthError(t.exception)
                                login(mode)
                            }
                        }
                    }
                }
            }
        }
        submitBtn=primaryButton(submitLabel,R.color.gold){submitAction()}
        add(body,submitBtn,10)
        if(mode=="login"){
            val regBtn=outlinedButton(getString(R.string.auth_account_link, getString(R.string.auth_no_account), getString(R.string.auth_to_register)),R.color.outline,R.color.text){
                if(!busy){
                    authDraftEmail=emailField.text()
                    authError=null
                    authSuccess=null
                    login("register")
                }
            }
            secondaryActions.add(regBtn)
            add(body,regBtn,8)
        }else{
            val backLabel=if(mode=="register")getString(R.string.auth_account_link, getString(R.string.auth_have_account), getString(R.string.auth_to_login)) else getString(R.string.auth_back_to_login)
            val backBtn=outlinedButton(backLabel,R.color.outline,R.color.text){
                if(!busy){
                    authDraftEmail=emailField.text()
                    authError=null
                    authSuccess=null
                    login("login")
                }
            }
            secondaryActions.add(backBtn)
            add(body,backBtn,8)
        }
        if(BuildConfig.DEBUG && mode=="login"){
            dividerLine(body,14)
            surfaceCard(body,R.color.surface,R.color.outline,18,14,12,8){devCard->
                val badgeRow=horizontal()
                badgeRow.addView(devBadge())
                badgeRow.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
                badgeRow.addView(eyebrowText(getString(R.string.auth_debug_eyebrow),R.color.muted))
                add(devCard,badgeRow,6)
                add(devCard,label(getString(R.string.auth_debug_desc),12,false,R.color.muted),10)
                val devBtn=secondaryButton(getString(R.string.auth_debug_cta)){
                    if(!busy){
                        authError=null
                        authSuccess=null
                        open("local-preview",true)
                    }
                }
                secondaryActions.add(devBtn)
                devCard.addView(devBtn)
            }
        }
    }
    private fun home(){page="home";
        val b=frame(getString(R.string.ui_text_164),"");
        val d=data?:return
        val loc=Locale("id","ID")
        val today=LocalDate.now()

        add(b,label(today.format(DateTimeFormatter.ofPattern("EEEE · d MMMM",loc)).uppercase(loc),11,true,R.color.muted).apply{letterSpacing=0.1f},0)
        add(b,label(getString(R.string.home_welcome),26,true).apply{letterSpacing=-0.02f},0)
        add(b,label(getString(R.string.home_tagline),14,false,R.color.muted),16)

        val monthly=d.receipts.filter{it.date.startsWith(today.toString().take(7))}

        // Gold hero: real monthly total + count only. Art is decorative, low-alpha, and clipped by the rounded outline.
        val hero=FrameLayout(this).apply{background=bg(R.color.gold,24);clipToOutline=true}
        hero.addView(ImageView(this).apply{setImageResource(R.drawable.ic_hero_art);
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},
            FrameLayout.LayoutParams(dp(128),dp(128),Gravity.TOP or Gravity.END).apply{topMargin=dp(-12);marginEnd=dp(-12)})
        val inner=column().apply{setPadding(dp(20),dp(16),dp(20),dp(16))}
        add(inner,label(getString(R.string.home_archive_month, today.format(DateTimeFormatter.ofPattern("MMMM",loc)).uppercase(loc)),11,true,R.color.ink).apply{letterSpacing=0.1f;alpha=0.72f},4)
        add(inner,label(money(monthly.sumOf{r->r.total}),34,true,R.color.ink).apply{
            setTypeface(Typeface.create("sans-serif-black",Typeface.NORMAL));
            letterSpacing=-0.02f;
            maxLines=1;
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this,22,34,1,TypedValue.COMPLEX_UNIT_SP)},2)
        add(inner,label(if(monthly.isEmpty()) getString(R.string.home_month_empty) else getString(R.string.home_month_count, monthly.size),13,false,R.color.ink).apply{alpha=0.82f},12)
        inner.addView(MaterialButton(this).apply{text=getString(R.string.ui_text_68);
            isAllCaps=false;
            textSize=14f;
            setTypeface(typeface,Typeface.BOLD);
            minimumHeight=dp(48);
            minHeight=dp(48);
            insetTop=dp(4);
            insetBottom=dp(4);
            cornerRadius=dp(14);
            backgroundTintList=ColorStateList.valueOf(c(R.color.ink));
            setTextColor(c(R.color.paper));
            icon=ContextCompat.getDrawable(this@MainActivity,R.drawable.ic_scan);
            iconTint=ColorStateList.valueOf(c(R.color.paper));
            iconSize=dp(18);
            iconPadding=dp(8);
            rippleColor=ColorStateList.valueOf(tinted(R.color.paper,64));
            setOnClickListener{if(!busy&&!scanBusy)scanMenu()}},
            LinearLayout.LayoutParams(-2,-2).apply{topMargin=dp(-4);bottomMargin=dp(-4)})
        hero.addView(inner,FrameLayout.LayoutParams(-1,-2))
        add(b,hero,16)

        val grid=horizontal()
        grid.isBaselineAligned=false
        grid.addView(moduleCard(R.drawable.ic_basket,R.color.accent_mint,R.color.mint,getString(R.string.home_smart_basket),getString(R.string.home_basket_count, d.baskets.count { !it.archived }),getString(R.string.home_shopping_summary),R.id.nav_shopping),
            LinearLayout.LayoutParams(0,-1,1f).apply{marginEnd=dp(6)})
        grid.addView(moduleCard(R.drawable.ic_split,R.color.accent_lavender,R.color.lavender,getString(R.string.home_split_bill),getString(R.string.home_bill_count, d.bills.size),getString(R.string.home_split_summary),R.id.nav_split),
            LinearLayout.LayoutParams(0,-1,1f).apply{marginStart=dp(6)})
        add(b,grid,16)

        val recentsTop=horizontal()
        recentsTop.addView(label(getString(R.string.ui_text_152),18,true).apply{letterSpacing=-0.02f},LinearLayout.LayoutParams(0,-2,1f))
        val seeAll=horizontal().apply{minimumHeight=dp(48);
            setPadding(dp(8),0,dp(4),0);
            background=pressed(null,12,null,0,R.color.gold);
            isClickable=true;
            isFocusable=true;
            contentDescription=getString(R.string.home_view_all_receipts);
            setOnClickListener{goTab(R.id.nav_archive)}}
        seeAll.addView(label(getString(R.string.home_view_all),13,true,R.color.accent_gold))
        seeAll.addView(ImageView(this).apply{setImageResource(R.drawable.ic_chevron_right);
            imageTintList=ColorStateList.valueOf(c(R.color.accent_gold));
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(18),dp(18)))
        recentsTop.addView(seeAll)
        add(b,recentsTop,4)

        if(d.receipts.isEmpty()){
            val ev=horizontal()
            ev.background=bg(R.color.surface,20,R.color.outline)
            ev.setPadding(dp(16),dp(12),dp(16),dp(12))
            ev.addView(ImageView(this).apply{setImageResource(R.drawable.ic_empty_receipts);
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(84),dp(84)).apply{marginEnd=dp(12)})
            val col=column()
            col.addView(label(getString(R.string.home_empty_title),16,true))
            col.addView(label(getString(R.string.home_empty_desc),13,false,R.color.muted))
            col.addView(MaterialButton(this,null,com.google.android.material.R.attr.materialButtonOutlinedStyle).apply{text=getString(R.string.ui_text_68);
                isAllCaps=false;
                minimumHeight=dp(48);
                minHeight=dp(48);
                insetTop=dp(4);
                insetBottom=dp(4);
                cornerRadius=dp(14);
                strokeColor=ColorStateList.valueOf(c(R.color.accent_gold));
                setTextColor(c(R.color.accent_gold));
                icon=ContextCompat.getDrawable(this@MainActivity,R.drawable.ic_scan);
                iconTint=ColorStateList.valueOf(c(R.color.accent_gold));
                iconSize=dp(18);
                iconPadding=dp(8);
                rippleColor=ColorStateList.valueOf(tinted(R.color.gold,48));
                setOnClickListener{if(!busy&&!scanBusy)scanMenu()}},LinearLayout.LayoutParams(-2,-2).apply{topMargin=dp(4);bottomMargin=dp(-4)})
            ev.addView(col,LinearLayout.LayoutParams(0,-2,1f))
            add(b,ev,8)
        }else{
            d.receipts.take(4).forEach{r->receiptCard(b,r)}
        }
    }
    private fun moduleCard(icon:Int,accent:Int,fill:Int,title:String,count:String,support:String,tab:Int):View{
        val card=tappable{goTab(tab)}
        card.contentDescription=getString(R.string.home_module_description, title, count)
        val col=column().apply{setPadding(dp(14),dp(14),dp(12),dp(14))}
        val top=horizontal()
        top.addView(tile(icon,accent,fill),LinearLayout.LayoutParams(dp(36),dp(36)))
        top.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
        top.addView(ImageView(this).apply{setImageResource(R.drawable.ic_chevron_right);
            imageTintList=ColorStateList.valueOf(c(R.color.muted));
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(20),dp(20)))
        col.addView(top)
        col.addView(label(title,15,true).apply{letterSpacing=-0.01f;setPadding(0,dp(10),0,0)})
        col.addView(label(count,13,true,accent))
        col.addView(label(support,11,false,R.color.muted))
        card.addView(col,FrameLayout.LayoutParams(-1,-2))
        return card
    }
    private fun receiptCard(box:LinearLayout,r:Receipt){
        val row=tappable(16){receiptDetail(r.id)}
        val inner=horizontal().apply{setPadding(dp(12),dp(10),dp(12),dp(10));minimumHeight=dp(64)}
        inner.addView(tile(R.drawable.ic_receipt,R.color.accent_gold,R.color.gold,40,22),LinearLayout.LayoutParams(dp(40),dp(40)).apply{marginEnd=dp(12)})
        val texts=column()
        texts.addView(label(r.merchant,14,true).apply{maxLines=1;ellipsize=TextUtils.TruncateAt.END})
        texts.addView(label(getString(R.string.home_receipt_date_category, r.date, r.category),12,false,R.color.muted).apply{maxLines=1;ellipsize=TextUtils.TruncateAt.END})
        inner.addView(texts,LinearLayout.LayoutParams(0,-2,1f))
        inner.addView(label(money(r.total),14,true).apply{maxLines=1;setPadding(dp(8),0,0,0)})
        inner.addView(ImageView(this).apply{setImageResource(R.drawable.ic_chevron_right);
            imageTintList=ColorStateList.valueOf(c(R.color.muted));
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(18),dp(18)).apply{marginStart=dp(4)})
        row.addView(inner,FrameLayout.LayoutParams(-1,-2))
        add(box,row,8)
    }
    private fun archive(){
        page="archive"
        val compact = resources.configuration.screenHeightDp < 480
        val b = frame(
            getString(R.string.ui_text_149),
            if (compact) "" else getString(R.string.ui_text_148)
        )
        val rows=data?.receipts.orEmpty()

        val topBar=horizontal().apply{gravity=Gravity.CENTER_VERTICAL}
        val countLabel=label("",13,true,R.color.muted)
        topBar.addView(countLabel,LinearLayout.LayoutParams(0,-2,1f))
        val sortLabels=mapOf(
            "newest" to getString(R.string.archive_sort_newest),
            "oldest" to getString(R.string.archive_sort_oldest),
            "highest" to getString(R.string.archive_sort_highest),
            "lowest" to getString(R.string.archive_sort_lowest),
            "name" to getString(R.string.archive_sort_name)
        )
        lateinit var sortBtn:MaterialButton
        lateinit var refreshArchive:()->Unit
        sortBtn=outlinedButton(sortLabels[archiveSort]?:getString(R.string.archive_sort_newest),R.color.outline,R.color.text,R.drawable.ic_sort){
            val keys=listOf("newest","oldest","highest","lowest","name")
            val labels=keys.map{sortLabels[it]!!}.toTypedArray()
            MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.archive_sort_label))
                .setSingleChoiceItems(labels,keys.indexOf(archiveSort).coerceAtLeast(0)){dialog,which->
                    archiveSort=keys[which]
                    sortBtn.text=labels[which]
                    dialog.dismiss()
                    refreshArchive()
                }
                .setNegativeButton(getString(R.string.ui_text_183),null)
                .show()
        }.apply{
            minimumHeight=dp(48)
            minHeight=dp(48)
            textSize=12f
            setPadding(dp(12),0,dp(12),0)
        }
        topBar.addView(sortBtn,LinearLayout.LayoutParams(-2,-2).apply{marginEnd=dp(8)})
        val addBtn=primaryButton(getString(R.string.ui_text_146),R.color.gold,R.drawable.ic_add){
            if(!busy&&!scanBusy)scanMenu()
        }.apply{
            minimumHeight=dp(48)
            minHeight=dp(48)
            textSize=12f
            setPadding(dp(12),0,dp(14),0)
        }
        topBar.addView(addBtn,LinearLayout.LayoutParams(-2,-2))
        val controls = if (compact) column().apply { visibility = View.GONE } else b
        add(controls, topBar, 10)

        val searchParent = if (compact) {
            val searchRow = horizontal().apply { gravity = Gravity.CENTER_VERTICAL }
            val fieldColumn = column()
            searchRow.addView(fieldColumn, LinearLayout.LayoutParams(0, -2, 1f))
            lateinit var options: ImageButton
            options = headerIconButton(R.drawable.ic_sort, getString(R.string.archive_options_show)) {
                controls.visibility = if (controls.visibility == View.GONE) View.VISIBLE else View.GONE
                options.contentDescription = getString(
                    if (controls.visibility == View.VISIBLE) R.string.archive_options_hide else R.string.archive_options_show
                )
            }
            searchRow.addView(options, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
            add(b, searchRow, 4)
            add(b, controls, 0)
            fieldColumn
        } else b

        val searchField=formField(
            searchParent,
            getString(R.string.ui_text_147),
            archiveQuery,
            InputType.TYPE_CLASS_TEXT,
            imeOptions=EditorInfo.IME_ACTION_SEARCH,
            boxBgColorRes=R.color.surface,
            gapDp=if (compact) 0 else 8,
            leadingIconRes=R.drawable.ic_search,
            clearable=true
        )

        val filterScroll=HorizontalScrollView(this).apply{
            isHorizontalScrollBarEnabled=false
            clipToPadding=false
        }
        val chipGroup=ChipGroup(this).apply{
            isSingleSelection=true
            isSelectionRequired=true
            isSingleLine=true
            chipSpacingHorizontal=dp(8)
        }
        val filters=listOf(getString(R.string.archive_filter_all),getString(R.string.archive_filter_fav))+categories
        if(archiveFilter !in filters)archiveFilter=filters.first()
        val chipStrokeStates=ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),
            intArrayOf(c(R.color.accent_gold),c(R.color.outline))
        )
        val chipBgStates=ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),
            intArrayOf(tinted(R.color.gold,42),c(R.color.surface))
        )
        val chipTextStates=ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),
            intArrayOf(c(R.color.accent_gold),c(R.color.muted))
        )
        val filterChips=mutableMapOf<String,Chip>()
        filters.forEach{f->
            val chip=Chip(this).apply{
                id=View.generateViewId()
                text=f
                isCheckable=true
                isCheckedIconVisible=false
                chipCornerRadius=dp(12).toFloat()
                chipStrokeWidth=dp(1).toFloat()
                chipStrokeColor=chipStrokeStates
                chipBackgroundColor=chipBgStates
                setTextColor(chipTextStates)
                textSize=12f
                minHeight=dp(40)
                setEnsureMinTouchTargetSize(true)
            }
            chipGroup.addView(chip)
            filterChips[f]=chip
            if(f==archiveFilter)chipGroup.check(chip.id)
        }
        filterScroll.addView(chipGroup)
        add(controls, filterScroll, 10)

        val emptyContainer=column()
        add(b,emptyContainer,0)

        val list=RecyclerView(this).apply{
            layoutManager=LinearLayoutManager(this@MainActivity)
            isNestedScrollingEnabled=false
        }
        add(b,list,4)
        val adapter=ReceiptAdapter{receiptDetail(it.id)}
        list.adapter=adapter

        refreshArchive={
            val q=searchField.text().lowercase(Locale.ROOT)
            archiveQuery=searchField.text()
            val allLabel=getString(R.string.archive_filter_all)
            val favLabel=getString(R.string.archive_filter_fav)
            val f=archiveFilter
            val filtered=rows.filter{r->
                val matchesCat=(f==allLabel)||(f==favLabel && r.favorite)||(r.category==f)
                val matchesQuery=q.isBlank()||listOf(
                    r.merchant,
                    r.date,
                    r.category,
                    r.notes,
                    r.raw,
                    r.total.toString(),
                    data?.items?.get(r.id)?.joinToString(" "){it.name}.orEmpty()
                ).any{it.lowercase(Locale.ROOT).contains(q)}
                matchesCat && matchesQuery
            }
            val sorted=when(archiveSort){
                "oldest" -> filtered.sortedWith(compareBy<Receipt>{it.date}.thenBy{it.created})
                "highest" -> filtered.sortedWith(compareByDescending<Receipt>{it.total}.thenByDescending{it.date})
                "lowest" -> filtered.sortedWith(compareBy<Receipt>{it.total}.thenByDescending{it.date})
                "name" -> filtered.sortedWith(compareBy<Receipt>{it.merchant.lowercase(Locale.ROOT)}.thenByDescending{it.date})
                else -> filtered.sortedWith(compareByDescending<Receipt>{it.date}.thenByDescending{it.created})
            }
            adapter.rows=sorted
            adapter.notifyDataSetChanged()

            countLabel.text=when{
                sorted.size==rows.size -> getString(R.string.archive_saved_count, rows.size)
                else -> getString(R.string.archive_filtered_count, sorted.size, rows.size)
            }

            emptyContainer.removeAllViews()
            if(rows.isEmpty()){
                list.visibility=View.GONE
                emptyContainer.visibility=View.VISIBLE
                surfaceCard(emptyContainer,R.color.surface,R.color.outline,20,20,20,8){ev->
                    ev.gravity=Gravity.CENTER_HORIZONTAL
                    ev.addView(ImageView(this).apply{
                        setImageResource(R.drawable.ic_empty_receipts)
                        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },LinearLayout.LayoutParams(dp(92),dp(92)).apply{bottomMargin=dp(8)})
                    add(ev,label(getString(R.string.archive_empty_title),18,true).apply{gravity=Gravity.CENTER},4)
                    add(ev,label(getString(R.string.archive_empty_desc),13,false,R.color.muted).apply{gravity=Gravity.CENTER},14)
                    ev.addView(primaryButton(getString(R.string.ui_text_68),R.color.gold,R.drawable.ic_scan){
                        if(!busy&&!scanBusy)scanMenu()
                    },LinearLayout.LayoutParams(-1,-2))
                }
            }else if(sorted.isEmpty()){
                list.visibility=View.GONE
                emptyContainer.visibility=View.VISIBLE
                surfaceCard(emptyContainer,R.color.surface,R.color.outline,20,20,18,8){ev->
                    ev.gravity=Gravity.CENTER_HORIZONTAL
                    ev.addView(tile(R.drawable.ic_search,R.color.accent_gold,R.color.gold,44,22),LinearLayout.LayoutParams(dp(44),dp(44)).apply{bottomMargin=dp(10)})
                    add(ev,label(getString(R.string.archive_no_results_title),17,true).apply{gravity=Gravity.CENTER},4)
                    add(ev,label(getString(R.string.archive_no_results_desc),13,false,R.color.muted).apply{gravity=Gravity.CENTER},14)
                    ev.addView(outlinedButton(getString(R.string.archive_reset_filter),R.color.accent_gold,R.color.accent_gold){
                        archiveQuery=""
                        archiveFilter=allLabel
                        archiveSort="newest"
                        sortBtn.text=sortLabels[archiveSort]
                        searchField.edit.setText("")
                        filterChips[allLabel]?.id?.let{chipGroup.check(it)}
                        refreshArchive()
                    },LinearLayout.LayoutParams(-1,-2))
                }
            }else{
                emptyContainer.visibility=View.GONE
                list.visibility=View.VISIBLE
            }
        }

        searchField.edit.addTextChangedListener(object:TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){refreshArchive()}
            override fun afterTextChanged(s:Editable?){}
        })
        chipGroup.setOnCheckedStateChangeListener{_,checkedIds->
            val checkedId=checkedIds.firstOrNull()
            val chosen=filterChips.entries.firstOrNull{it.value.id==checkedId}?.key
            if(chosen!=null){
                archiveFilter=chosen
                refreshArchive()
            }
        }
        refreshArchive()
    }
    private inner class ReceiptAdapter(val click:(Receipt)->Unit):RecyclerView.Adapter<ReceiptAdapter.Holder>(){
        var rows:List<Receipt> = emptyList()
        inner class Holder(v:View):RecyclerView.ViewHolder(v){
            val title:TextView=v.findViewById(R.id.row_title)
            val sub:TextView=v.findViewById(R.id.row_subtitle)
            val amount:TextView=v.findViewById(R.id.row_amount)
            val fav:ImageView=v.findViewById(R.id.row_favorite)
        }
        override fun onCreateViewHolder(parent:ViewGroup,viewType:Int)=Holder(layoutInflater.inflate(R.layout.row_receipt,parent,false))
        override fun getItemCount()=rows.size
        override fun onBindViewHolder(h:Holder,pos:Int){
            val r=rows[pos]
            h.title.text=r.merchant
            h.sub.text=getString(R.string.home_receipt_date_category, r.date, r.category)
            h.amount.text=money(r.total)
            h.fav.visibility=if(r.favorite)View.VISIBLE else View.GONE
            h.itemView.setOnClickListener{click(r)}
        }
    }
    private fun openExternalPhoto(photo:File){
        val uri=FileProvider.getUriForFile(this,"$packageName.files",photo)
        try{
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }catch(_:Exception){
            message(getString(R.string.ui_text_143))
        }
    }
    private fun receiptDetail(id:String){
        val r=data?.receipts?.find{it.id==id}?:return
        page="receipt"
        val b=frame(getString(R.string.ui_text_145),r.date,true)

        surfaceCard(b,R.color.paper,null,22,18,16,12){paperCard->
            val headRow=horizontal()
            headRow.addView(eyebrowText(getString(R.string.receipt_eyebrow),R.color.paper_ink).apply{alpha=0.65f},LinearLayout.LayoutParams(0,-2,1f))
            if(r.favorite){
                headRow.addView(pillBadge(getString(R.string.receipt_favorite_badge),R.color.ink,R.color.gold))
            }
            add(paperCard,headRow,4)
            add(paperCard,label(r.merchant,22,true,R.color.paper_ink).apply{letterSpacing=-0.02f},2)
            add(paperCard,label(r.category,13,false,R.color.paper_ink).apply{alpha=0.72f},10)
            add(paperCard,label(money(r.total),32,true,R.color.paper_ink).apply{
                setTypeface(Typeface.create("sans-serif-black",Typeface.NORMAL))
                letterSpacing=-0.02f
            },2)
            val divider=View(this).apply{
                setBackgroundColor(c(R.color.paper_ink))
                alpha=0.14f
            }
            paperCard.addView(divider,LinearLayout.LayoutParams(-1,dp(1)).apply{topMargin=dp(8);bottomMargin=dp(8)})
            add(paperCard,label(getString(R.string.receipt_date_row_fmt,r.date),13,false,R.color.paper_ink).apply{alpha=0.8f},0)
        }

        val photo=ws?.photo(r.image)
        if(photo!=null){
            val photoCard=tappableCard(18,R.color.surface,R.color.outline,1){
                showPhotoDialog(photo,r.merchant){openExternalPhoto(photo)}
            }
            val row=horizontal().apply{setPadding(dp(12),dp(10),dp(12),dp(10))}
            val thumb=ImageView(this).apply{
                scaleType=ImageView.ScaleType.CENTER_CROP
                clipToOutline=true
                background=surfaceDrawable(R.color.ink,12,R.color.outline)
                contentDescription=getString(R.string.receipt_photo_attached)
            }
            ReceiptImages.decodeBoundedBitmap(photo,360)?.let{thumb.setImageBitmap(it)}
            row.addView(thumb,LinearLayout.LayoutParams(dp(56),dp(72)).apply{marginEnd=dp(12)})
            val col=column()
            col.addView(label(getString(R.string.receipt_photo_attached),14,true))
            col.addView(label(getString(R.string.review_photo_tap_preview),12,false,R.color.muted))
            row.addView(col,LinearLayout.LayoutParams(0,-2,1f))
            row.addView(ImageView(this).apply{
                setImageResource(R.drawable.ic_zoom)
                imageTintList=ColorStateList.valueOf(c(R.color.accent_gold))
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },LinearLayout.LayoutParams(dp(20),dp(20)))
            photoCard.addView(row,FrameLayout.LayoutParams(-1,-2))
            add(b,photoCard,12)
        }else if(r.image.isNotBlank()){
            statusBanner(b,R.drawable.ic_warning,R.color.accent_gold,R.color.gold,getString(R.string.receipt_photo_attached),getString(R.string.receipt_photo_missing))
        }

        section(b,getString(R.string.ui_text_142))
        val items=data?.items?.get(id).orEmpty()
        if(items.isEmpty()){
            surfaceCard(b,R.color.surface,R.color.outline,16,14,12,10){
                it.addView(label(getString(R.string.receipt_no_items),13,false,R.color.muted))
            }
        }else{
            items.forEach{item->
                surfaceCard(b,R.color.surface,R.color.outline,16,14,12,8){cardBox->
                    val topRow=horizontal().apply{gravity=Gravity.TOP}
                    val left=column()
                    left.addView(label(item.name,15,true).apply{setPadding(0,0,0,dp(2))})
                    val qtyDesc=if(item.quantityMilli>0L){
                        val perUnit=if(item.verified){
                            runCatching{
                                BigDecimal.valueOf(item.amount).multiply(BigDecimal.valueOf(1000))
                                    .divide(BigDecimal.valueOf(item.quantityMilli),0,RoundingMode.HALF_UP).longValueExact()
                            }.getOrNull()?.let{" · ≈ ${money(it)}/${item.unit}"}.orEmpty()
                        }else ""
                        "${qty(item.quantityMilli)} ${item.unit}$perUnit"
                    }else{
                        getString(R.string.receipt_qty_unverified)
                    }
                    left.addView(label(qtyDesc,12,false,R.color.muted).apply{setPadding(0,0,0,0)})
                    topRow.addView(left,LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=dp(8)})
                    val right=column().apply{gravity=Gravity.END}
                    right.addView(label(money(item.amount),15,true).apply{setPadding(0,0,0,dp(2))})
                    if(!item.verified){
                        right.addView(pillBadge(getString(R.string.review_item_unverified),R.color.accent_gold,R.color.gold))
                    }
                    topRow.addView(right)
                    cardBox.addView(topRow)
                }
            }
        }

        if(r.notes.isNotBlank()){
            surfaceCard(b,R.color.surface,R.color.outline,16,14,12,10){
                add(it,eyebrowText(getString(R.string.ui_text_123),R.color.muted),2)
                it.addView(label(r.notes,13,false,R.color.text))
            }
        }

        if(r.raw.isNotBlank()){
            add(b,outlinedButton(getString(R.string.ui_text_141),R.color.outline,R.color.text,R.drawable.ic_text){
                showRawTextDialog(getString(R.string.ui_text_140),r.raw)
            },10)
        }

        pair(
            b,
            outlinedButton(getString(R.string.ui_text_95),R.color.outline,R.color.text,R.drawable.ic_edit){receiptEditor(r)},
            secondaryButton(getString(if(r.favorite)R.string.receipt_favorite_remove else R.string.receipt_favorite_add),if(r.favorite)R.drawable.ic_star else R.drawable.ic_star_outline){
                mutate({r.favorite=!r.favorite;it.dao.updateReceipt(r)},{receiptDetail(id)})
            }
        )
        add(b,button(getString(R.string.ui_text_139),R.color.lavender){splitEditor(r)})
        add(b,button(getString(R.string.ui_text_61),R.color.mint){chooseBasket(r)})
        add(b,destructiveButton(getString(R.string.ui_text_138),R.drawable.ic_delete){
            confirm(getString(R.string.ui_text_137),getString(R.string.receipt_delete_impact)){
                mutate({it.deleteReceipt(id)},{archive()})
            }
        })
    }

    private fun scanMenu(){
        if(ws==null||scanBusy||busy)return
        val sheet=BottomSheetDialog(this)
        val root=column().apply{
            background=GradientDrawable().apply{
                setColor(c(R.color.surface))
                cornerRadii=floatArrayOf(dp(24).toFloat(),dp(24).toFloat(),dp(24).toFloat(),dp(24).toFloat(),0f,0f,0f,0f)
            }
            setPadding(dp(20),dp(12),dp(20),dp(24)+systemBars.bottom)
        }
        val handle=View(this).apply{
            background=surfaceDrawable(R.color.outline,4)
        }
        root.addView(handle,LinearLayout.LayoutParams(dp(40),dp(4)).apply{
            gravity=Gravity.CENTER_HORIZONTAL
            bottomMargin=dp(16)
        })
        add(root,label(getString(R.string.ui_text_135),20,true).apply{letterSpacing=-0.02f},2)
        add(root,label(getString(R.string.scan_sheet_subtitle),13,false,R.color.muted),14)

        fun optionRow(icon:Int,tint:Int,fill:Int,title:String,desc:String,onClick:()->Unit){
            val card=tappableCard(16,R.color.card,R.color.outline,1){
                sheet.dismiss()
                onClick()
            }
            val row=horizontal().apply{
                setPadding(dp(14),dp(12),dp(12),dp(12))
                minimumHeight=dp(64)
            }
            row.addView(tile(icon,tint,fill,42,22),LinearLayout.LayoutParams(dp(42),dp(42)).apply{marginEnd=dp(12)})
            val col=column()
            col.addView(label(title,15,true).apply{setPadding(0,0,0,dp(2))})
            col.addView(label(desc,12,false,R.color.muted).apply{setPadding(0,0,0,0)})
            row.addView(col,LinearLayout.LayoutParams(0,-2,1f))
            row.addView(ImageView(this).apply{
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList=ColorStateList.valueOf(c(R.color.muted))
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },LinearLayout.LayoutParams(dp(18),dp(18)))
            card.addView(row,FrameLayout.LayoutParams(-1,-2))
            add(root,card,10)
        }

        optionRow(R.drawable.ic_camera,R.color.accent_gold,R.color.gold,getString(R.string.scan_opt_camera_title),getString(R.string.scan_opt_camera_desc)){launchCameraEntry()}
        optionRow(R.drawable.ic_gallery,R.color.accent_mint,R.color.mint,getString(R.string.scan_opt_gallery_title),getString(R.string.scan_opt_gallery_desc)){launchGalleryEntry()}
        optionRow(R.drawable.ic_edit,R.color.accent_lavender,R.color.lavender,getString(R.string.scan_opt_manual_title),getString(R.string.scan_opt_manual_desc)){receiptEditor(null)}

        sheet.setContentView(root)
        sheet.show()
    }

    private fun launchGalleryEntry(){
        if (scanBusy || busy || !mediaRequests.begin(WorkspaceMediaAction.GALLERY, ws?.owner)) return
        pick.launch(arrayOf("image/*"))
    }

    private fun launchCameraEntry(){
        if(ws==null||scanBusy||busy)return
        if (hasCameraPermission()) {
            openCameraScanner(permissionDenied = false)
        } else if (mediaRequests.begin(WorkspaceMediaAction.PERMISSION, ws?.owner)) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun launchSystemCameraFallback(){
        if (!mediaRequests.begin(WorkspaceMediaAction.CAPTURE, ws?.owner)) return
        val f=ReceiptImages.newCaptureFile(cacheDir)
        captureFile=f
        try{
            take.launch(FileProvider.getUriForFile(this,"$packageName.files",f))
        }catch(_:Exception){
            f.delete()
            mediaRequests.consume(WorkspaceMediaAction.CAPTURE, ws?.owner)
            captureFile=null
            message(getString(R.string.ui_text_134))
        }
    }

    private fun stopCamera(){
        runCatching{cameraProvider?.unbindAll()}
        activeCamera=null
        imageCapture=null
    }

    private fun openCameraScanner(permissionDenied:Boolean){
        if(ws==null)return
        stopCamera()
        page="camera"
        header.visibility=View.GONE
        header.removeAllViews()
        content.removeAllViews()
        setPrimaryNav(false)

        val camView=layoutInflater.inflate(R.layout.screen_camera,content,false)
        content.addView(camView)

        val previewView=camView.findViewById<PreviewView>(R.id.camera_preview)
        val overlayView=camView.findViewById<View>(R.id.camera_overlay)
        val topBar=camView.findViewById<View>(R.id.camera_top_bar)
        val hintView=camView.findViewById<View>(R.id.camera_hint)
        val bottomBar=camView.findViewById<View>(R.id.camera_bottom_bar)
        val flashBtn=camView.findViewById<ImageButton>(R.id.camera_flash)
        val closeBtn=camView.findViewById<ImageButton>(R.id.camera_close)
        val shutterBtn=camView.findViewById<MaterialButton>(R.id.camera_shutter_btn)
        val galleryBtn=camView.findViewById<MaterialButton>(R.id.camera_gallery_btn)
        val manualBtn=camView.findViewById<MaterialButton>(R.id.camera_manual_btn)
        val fallbackScroll=camView.findViewById<ScrollView>(R.id.camera_fallback_scroll)
        val fallbackBox=camView.findViewById<LinearLayout>(R.id.camera_fallback_container)

        closeBtn.setOnClickListener{stopCamera();showTab()}
        galleryBtn.setOnClickListener{stopCamera();launchGalleryEntry()}
        manualBtn.setOnClickListener{stopCamera();receiptEditor(null)}

        fun updateFlashUi(){
            val icon=when(flashMode){
                ImageCapture.FLASH_MODE_ON -> R.drawable.ic_flash_on
                ImageCapture.FLASH_MODE_OFF -> R.drawable.ic_flash_off
                else -> R.drawable.ic_flash_auto
            }
            flashBtn.setImageResource(icon)
        }
        updateFlashUi()

        fun showFallback(denied:Boolean,allowSystemCamera:Boolean){
            stopCamera()
            previewView.visibility=View.GONE
            overlayView.visibility=View.GONE
            topBar.visibility=View.GONE
            hintView.visibility=View.GONE
            bottomBar.visibility=View.GONE
            fallbackScroll.visibility=View.VISIBLE
            fallbackBox.removeAllViews()
            val top=horizontal()
            top.addView(headerIconButton(R.drawable.ic_back,getString(R.string.action_back)){showTab()},LinearLayout.LayoutParams(dp(48),dp(48)).apply{marginEnd=dp(12)})
            top.addView(label(getString(R.string.ui_text_68),22,true),LinearLayout.LayoutParams(0,-2,1f))
            add(fallbackBox,top,20)

            surfaceCard(fallbackBox,R.color.surface,R.color.outline,20,18,18,16){box->
                box.addView(tile(if(denied)R.drawable.ic_warning else R.drawable.ic_camera,R.color.accent_gold,R.color.gold,48,24),LinearLayout.LayoutParams(dp(48),dp(48)).apply{bottomMargin=dp(12)})
                add(box,label(getString(if(denied)R.string.camera_perm_title else R.string.camera_unavailable_title),18,true),6)
                add(box,label(getString(if(denied)R.string.camera_perm_desc else R.string.camera_unavailable_desc),13,false,R.color.muted),16)
                if(denied){
                    add(box,primaryButton(getString(R.string.camera_perm_retry),R.color.gold,R.drawable.ic_camera){
                        launchCameraEntry()
                    },8)
                    add(box,outlinedButton(getString(R.string.camera_perm_settings),R.color.outline,R.color.text){
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",packageName,null)))
                    },10)
                }else if(allowSystemCamera){
                    add(box,primaryButton(getString(R.string.camera_system_fallback),R.color.gold,R.drawable.ic_camera){
                        launchSystemCameraFallback()
                    },10)
                }
                add(box,secondaryButton(getString(R.string.scan_opt_gallery_title),R.drawable.ic_gallery){launchGalleryEntry()},8)
                box.addView(outlinedButton(getString(R.string.scan_opt_manual_title),R.color.outline,R.color.text,R.drawable.ic_edit){receiptEditor(null)})
            }
        }

        if(permissionDenied){
            showFallback(denied=true,allowSystemCamera=false)
            return
        }

        val token=generation
        val owner=ws?.owner?:return
        val future=ProcessCameraProvider.getInstance(this)
        future.addListener({
            if(isDestroyed||isFinishing||page!="camera"||token!=generation||ws?.owner!=owner)return@addListener
            try{
                val provider=future.get()
                cameraProvider=provider
                val selector=when{
                    provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                    provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> null
                }
                if(selector==null){
                    showFallback(denied=false,allowSystemCamera=true)
                    return@addListener
                }
                provider.unbindAll()
                val previewUseCase=Preview.Builder().build().also{
                    it.surfaceProvider=previewView.surfaceProvider
                }
                val captureUseCase=ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setFlashMode(flashMode)
                    .build()
                val camera=provider.bindToLifecycle(this,selector,previewUseCase,captureUseCase)
                activeCamera=camera
                imageCapture=captureUseCase

                val hasFlash=camera.cameraInfo.hasFlashUnit()
                flashBtn.visibility=if(hasFlash)View.VISIBLE else View.INVISIBLE
                flashBtn.setOnClickListener{
                    flashMode=when(flashMode){
                        ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                        ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                        else -> ImageCapture.FLASH_MODE_AUTO
                    }
                    captureUseCase.flashMode=flashMode
                    updateFlashUi()
                }

                var captureInFlight=false
                shutterBtn.setOnClickListener{
                    if(captureInFlight||scanBusy||busy)return@setOnClickListener
                    captureInFlight=true
                    shutterBtn.isEnabled=false
                    val rawCapture=ReceiptImages.newCaptureFile(cacheDir)
                    val outputOpts=ImageCapture.OutputFileOptions.Builder(rawCapture).build()
                    captureUseCase.takePicture(outputOpts,io,object:ImageCapture.OnImageSavedCallback{
                        override fun onImageSaved(outputFileResults:ImageCapture.OutputFileResults){
                            runOnUiThread{
                                if(isDestroyed||token!=generation||ws?.owner!=owner||imageCapture!==captureUseCase){
                                    rawCapture.delete()
                                    return@runOnUiThread
                                }
                                stopCamera()
                                normalizeCapturedFile(rawCapture,fromCamera=true)
                            }
                        }
                        override fun onError(exception:ImageCaptureException){
                            rawCapture.delete()
                            runOnUiThread{
                                captureInFlight=false
                                shutterBtn.isEnabled=true
                                if(!isDestroyed && imageCapture===captureUseCase){
                                    message(getString(R.string.camera_capture_error))
                                }
                            }
                        }
                    })
                }
            }catch(_:Exception){
                showFallback(denied=false,allowSystemCamera=true)
            }
        },ContextCompat.getMainExecutor(this))
    }

    private fun importImage(uri:Uri){
        work({_->
            ReceiptImages.normalizeFromUri(this,uri,cacheDir)
        },{normalized->
            previewImage(normalized,fromCamera=false)
        },onError={
            if(page=="camera" && ws!=null){
                openCameraScanner(permissionDenied=ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)
            }
        },errorMessage=getString(R.string.review_image_unreadable))
    }

    private fun normalizeCapturedFile(rawFile:File,fromCamera:Boolean){
        work({_->
            ReceiptImages.normalizeFromFile(rawFile,cacheDir,deleteSource=true)
        },{normalized->
            previewImage(normalized,fromCamera=fromCamera)
        },onError={
            rawFile.delete()
            if(page=="camera" && ws!=null){
                openCameraScanner(permissionDenied=ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)
            }
        },errorMessage=getString(R.string.review_image_unreadable))
    }

    private fun cancelPreview(){
        previewPhoto?.delete()
        previewPhoto=null
        showTab()
    }

    private fun previewImage(file:File,fromCamera:Boolean){
        if(ws==null||!file.isFile){
            file.delete()
            showTab()
            return
        }
        stopCamera()
        previewPhoto=file
        cameraSourceFromCamera=fromCamera
        page="preview"
        val b=frame(getString(R.string.preview_title),getString(R.string.preview_subtitle),true,onBack={cancelPreview()})

        val imageCard=tappableCard(20,R.color.ink,R.color.outline,1){
            showPhotoDialog(file,getString(R.string.preview_title))
        }
        val imageBox=column().apply{
            setPadding(dp(8),dp(8),dp(8),dp(8))
            gravity=Gravity.CENTER_HORIZONTAL
        }
        val previewView=ImageView(this).apply{
            adjustViewBounds=true
            scaleType=ImageView.ScaleType.FIT_CENTER
            maxHeight=dp(340)
            contentDescription=getString(R.string.preview_title)
        }
        ReceiptImages.decodeBoundedBitmap(file,1080)?.let{previewView.setImageBitmap(it)}
        imageBox.addView(previewView,LinearLayout.LayoutParams(-1,-2))
        val dims=ReceiptImages.readImageDimensions(file)
        if(dims!=null){
            imageBox.addView(label(getString(R.string.preview_image_dimensions, dims.first, dims.second, getString(R.string.review_photo_tap_preview)),11,false,R.color.muted).apply{
                gravity=Gravity.CENTER_HORIZONTAL
                setPadding(0,dp(6),0,dp(2))
            })
        }
        imageCard.addView(imageBox,FrameLayout.LayoutParams(-1,-2))
        add(b,imageCard,12)

        pair(
            b,
            secondaryButton(getString(R.string.preview_rotate),R.drawable.ic_rotate_right){
                val currentFile=previewPhoto?:return@secondaryButton
                work({_->ReceiptImages.rotateJpeg90(currentFile,cacheDir)},{rotated->
                    previewImage(rotated,cameraSourceFromCamera)
                })
            },
            outlinedButton(
                getString(if(fromCamera)R.string.preview_retake else R.string.preview_pick_other),
                R.color.outline,
                R.color.text,
                if(fromCamera)R.drawable.ic_camera else R.drawable.ic_gallery
            ){
                previewPhoto?.delete()
                previewPhoto=null
                if(fromCamera)launchCameraEntry() else launchGalleryEntry()
            }
        )

        add(b,primaryButton(getString(R.string.preview_start_ocr),R.color.gold,R.drawable.ic_scan){
            val currentFile=previewPhoto?:return@primaryButton
            if(!busy&&!scanBusy)recognize(currentFile)
        },8)
        add(b,outlinedButton(getString(R.string.preview_manual_skip),R.color.outline,R.color.text,R.drawable.ic_edit){
            val currentFile=previewPhoto
            previewPhoto=null
            receiptEditor(null,raw="",photo=currentFile)
        },8)
        add(b,textActionButton(getString(R.string.preview_cancel),R.color.accent_coral){
            cancelPreview()
        },4)
    }

    private fun cancelOcr(){
        ocrToken++
        scanBusy=false
        runCatching{activeRecognizer?.close()}
        activeRecognizer=null
        val f=previewPhoto
        if(f!=null && f.isFile){
            previewImage(f,cameraSourceFromCamera)
        }else{
            showTab()
        }
    }

    private fun showOcrFallback(file:File,isEmpty:Boolean){
        if(ws==null||!file.isFile){
            file.delete()
            showTab()
            return
        }
        previewPhoto=file
        page="ocr_error"
        val b=frame(getString(R.string.ui_text_133),getString(R.string.ui_text_132),true,onBack={cancelPreview()})
        statusBanner(
            b,
            R.drawable.ic_warning,
            if(isEmpty)R.color.accent_gold else R.color.accent_coral,
            if(isEmpty)R.color.gold else R.color.coral,
            getString(if(isEmpty)R.string.ocr_empty_title else R.string.ocr_failed_title),
            getString(if(isEmpty)R.string.ocr_empty_desc else R.string.ocr_failed_desc)
        )
        add(b,primaryButton(getString(R.string.ocr_retry),R.color.gold,R.drawable.ic_scan){
            recognize(file)
        },8)
        add(b,secondaryButton(getString(R.string.ocr_back_preview),R.drawable.ic_rotate_right){
            previewImage(file,cameraSourceFromCamera)
        },8)
        add(b,outlinedButton(getString(R.string.ocr_manual_continue),R.color.outline,R.color.text,R.drawable.ic_edit){
            previewPhoto=null
            receiptEditor(null,raw="",photo=file)
        },8)
        add(b,textActionButton(getString(R.string.preview_cancel),R.color.accent_coral){
            cancelPreview()
        },4)
    }

    private fun recognize(f:File){
        val currentOwner=ws?.owner
        if(currentOwner==null||scanBusy||!f.isFile){
            if(currentOwner==null)f.delete()
            return
        }
        val sessionToken=generation
        val myOcrToken=++ocrToken
        scanBusy=true
        previewPhoto=f
        page="ocr"
        val b=frame(getString(R.string.ui_text_133),getString(R.string.ui_text_132),true,onBack={cancelOcr()})

        surfaceCard(b,R.color.surface,R.color.outline,20,18,18,12){cardBox->
            cardBox.gravity=Gravity.CENTER_HORIZONTAL
            ReceiptImages.decodeBoundedBitmap(f,360)?.let{bmp->
                val thumb=ImageView(this).apply{
                    setImageBitmap(bmp)
                    scaleType=ImageView.ScaleType.CENTER_CROP
                    background=surfaceDrawable(R.color.ink,12,R.color.outline)
                    clipToOutline=true
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                cardBox.addView(thumb,LinearLayout.LayoutParams(dp(72),dp(92)).apply{bottomMargin=dp(14)})
            }
            val spinner=ProgressBar(this).apply{
                indeterminateTintList=ColorStateList.valueOf(c(R.color.accent_gold))
            }
            cardBox.addView(spinner,LinearLayout.LayoutParams(dp(40),dp(40)).apply{bottomMargin=dp(12)})
            add(cardBox,label(getString(R.string.ocr_processing_msg),15,true).apply{gravity=Gravity.CENTER},4)
            add(cardBox,label(getString(R.string.ocr_processing_note),12,false,R.color.muted).apply{gravity=Gravity.CENTER},14)
            cardBox.addView(outlinedButton(getString(R.string.preview_cancel),R.color.outline,R.color.text){
                cancelOcr()
            },LinearLayout.LayoutParams(-1,-2))
        }

        val recognizer=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        activeRecognizer=recognizer
        io.execute{
            val input=runCatching{
                require(f.isFile && f.length()>0L)
                InputImage.fromFilePath(applicationContext,Uri.fromFile(f))
            }
            runOnUiThread{
                if(isDestroyed||generation!=sessionToken||ocrToken!=myOcrToken||ws?.owner!=currentOwner){
                    runCatching{recognizer.close()}
                    if(activeRecognizer===recognizer)activeRecognizer=null
                    return@runOnUiThread
                }
                input.onSuccess{image->
                    recognizer.process(image).addOnCompleteListener{task->
                        runCatching{recognizer.close()}
                        if(activeRecognizer===recognizer)activeRecognizer=null
                        if(isDestroyed||generation!=sessionToken||ocrToken!=myOcrToken||ws?.owner!=currentOwner){
                            return@addOnCompleteListener
                        }
                        scanBusy=false
                        if(!task.isSuccessful){
                            showOcrFallback(f,isEmpty=false)
                            return@addOnCompleteListener
                        }
                        val result=task.result
                        val raw=result?.text.orEmpty()
                        if(raw.isBlank()){
                            showOcrFallback(f,isEmpty=true)
                            return@addOnCompleteListener
                        }
                        val ocrLines=result?.textBlocks.orEmpty().asSequence().flatMap{it.lines.asSequence()}
                            .take(501).toList()
                        val fragments=ocrLines.mapNotNull{line->
                            val points=line.cornerPoints?.takeIf{it.size==4}?:return@mapNotNull null
                            val left=(points[0].x+points[3].x)/2.0
                            val right=(points[1].x+points[2].x)/2.0
                            val leftY=(points[0].y+points[3].y)/2.0
                            val rightY=(points[1].y+points[2].y)/2.0
                            val height=(points[3].y+points[2].y-points[0].y-points[1].y)/2.0
                            if(right<=left || height<=0 || kotlin.math.abs(rightY-leftY)>0.35*(right-left)){
                                return@mapNotNull null
                            }
                            ReceiptOcrRows.Fragment(line.text,left,right,(leftY+rightY)/2,height,(rightY-leftY)/(right-left))
                        }
                        val parsed=ReceiptOcrRows.parse(raw,fragments.takeIf{it.size==ocrLines.size}.orEmpty())
                        previewPhoto=null
                        receiptEditor(null,raw,f,ocrParsed=parsed)
                    }
                }.onFailure{
                    runCatching{recognizer.close()}
                    if(activeRecognizer===recognizer)activeRecognizer=null
                    if(isDestroyed||generation!=sessionToken||ocrToken!=myOcrToken||ws?.owner!=currentOwner){
                        return@onFailure
                    }
                    scanBusy=false
                    showOcrFallback(f,isEmpty=false)
                }
            }
        }
    }

    private data class DraftItemSeed(
        val existingItemId:String?=null,
        val name:String="",
        val quantity:String="",
        val unit:String="pcs",
        val amount:String="",
        val unitPriceHint:Long?=null,
        val verified:Boolean=true,
        val userToggledVerify:Boolean=false,
        val isDerivedAmount:Boolean=false
    )

    private data class ReviewItemFields(
        val existingItemId:String?,
        val container:LinearLayout,
        val indexLabel:TextView,
        val statusBadge:TextView,
        val nameField:ReceiptlyUi.FormField,
        val qtyField:ReceiptlyUi.FormField,
        val unitField:ReceiptlyUi.FormField,
        val amountField:ReceiptlyUi.FormField,
        val unitPriceHintView:TextView,
        val verifyCheck:CheckBox,
        val unitPriceHint:Long?,
        var userToggledVerify:Boolean=false,
        var isDerivedAmount:Boolean=false
    )

    private fun restoreReviewDraft(jsonStr:String){
        val obj=runCatching{JSONObject(jsonStr)}.getOrNull()
        if(obj==null){showTab();return}
        val existingId=obj.optString("existingId").takeIf{it.isNotBlank()}
        val existing=existingId?.let{id->data?.receipts?.find{it.id==id}}
        val photoFile=obj.optString("photoPath").takeIf{it.isNotBlank()}?.let(::File)?.takeIf{it.isFile}
        val itemsArr=obj.optJSONArray("items")?:JSONArray()
        val seeds=(0 until itemsArr.length()).map{i->
            val itObj=itemsArr.getJSONObject(i)
            DraftItemSeed(
                existingItemId=itObj.optString("existingItemId").takeIf{it.isNotBlank()},
                name=itObj.optString("name"),
                quantity=itObj.optString("qty"),
                unit=itObj.optString("unit","pcs"),
                amount=itObj.optString("amount"),
                unitPriceHint=if(itObj.has("unitPriceHint") && !itObj.isNull("unitPriceHint"))itObj.optLong("unitPriceHint") else null,
                verified=itObj.optBoolean("verified",true),
                userToggledVerify=itObj.optBoolean("userToggledVerify",false),
                isDerivedAmount=itObj.optBoolean("isDerivedAmount",false)
            )
        }
        receiptEditor(
            existing=existing,
            raw=obj.optString("raw"),
            photo=photoFile,
            restoredMerchant=obj.optString("merchant"),
            restoredDate=obj.optString("date"),
            restoredTotal=obj.optString("total"),
            restoredCategory=obj.optString("category"),
            restoredNotes=obj.optString("notes"),
            restoredPhotoRemoved=obj.optBoolean("photoRemoved",false),
            restoredItems=seeds,
            restoredDirty=obj.optBoolean("dirty",true),
            restoredDerivedTotal=obj.optLong("derivedTotal", -1L).takeIf{it>=0L}
        )
    }

    private fun receiptEditor(
        existing:Receipt?,
        raw:String=existing?.raw.orEmpty(),
        photo:File?=null,
        restoredMerchant:String?=null,
        restoredDate:String?=null,
        restoredTotal:String?=null,
        restoredCategory:String?=null,
        restoredNotes:String?=null,
        restoredPhotoRemoved:Boolean=false,
        restoredItems:List<DraftItemSeed>?=null,
        restoredDirty:Boolean?=null,
        restoredDerivedTotal:Long?=null,
        ocrParsed:ReceiptLogic.Parsed?=null
    ){
        val owner=ws?.owner?:return
        draftPhoto=photo
        page="review"
        var photoRemoved=restoredPhotoRemoved
        reviewDirty=restoredDirty?:(existing==null && (raw.isNotBlank()||photo!=null))
        val b=frame(getString(if(existing==null)R.string.review_title_new else R.string.review_title_edit),getString(R.string.ui_text_128),true)
        val parsed=ocrParsed?:if(raw.isNotBlank()&&existing==null&&restoredItems==null)ReceiptLogic.parse(raw) else null
        val derivedTotal=parsed?.derivedTotal?:restoredDerivedTotal

        // 1. Compact image preview first
        val photoSection=column()
        add(b,photoSection,0)
        fun renderPhotoCard(){
            photoSection.removeAllViews()
            val activeFile=draftPhoto?:if(!photoRemoved && existing!=null && existing.image.isNotBlank())ws?.photo(existing.image) else null
            if(activeFile!=null){
                val card=tappableCard(18,R.color.surface,R.color.outline,1){
                    showPhotoDialog(activeFile,getString(R.string.receipt_photo_attached)){openExternalPhoto(activeFile)}
                }
                val row=horizontal().apply{setPadding(dp(12),dp(10),dp(10),dp(10))}
                val thumb=ImageView(this).apply{
                    scaleType=ImageView.ScaleType.CENTER_CROP
                    background=surfaceDrawable(R.color.ink,12,R.color.outline)
                    clipToOutline=true
                    contentDescription=getString(R.string.review_photo_ready)
                }
                ReceiptImages.decodeBoundedBitmap(activeFile,360)?.let{thumb.setImageBitmap(it)}
                row.addView(thumb,LinearLayout.LayoutParams(dp(56),dp(72)).apply{marginEnd=dp(12)})
                val col=column()
                col.addView(label(getString(R.string.review_photo_ready),14,true))
                col.addView(label(getString(R.string.review_photo_tap_preview),12,false,R.color.muted))
                row.addView(col,LinearLayout.LayoutParams(0,-2,1f))
                row.addView(compactIconButton(R.drawable.ic_delete,R.color.accent_coral,R.color.elevated,R.color.outline,getString(R.string.review_photo_remove)){
                    draftPhoto?.delete()
                    draftPhoto=null
                    photoRemoved=true
                    reviewDirty=true
                    renderPhotoCard()
                })
                card.addView(row,FrameLayout.LayoutParams(-1,-2))
                add(photoSection,card,12)
            }
        }
        renderPhotoCard()

        // 2. Editable merchant, date, total, category, and notes
        var selectedCategory=restoredCategory?:existing?.category?:"Lainnya"
        if(selectedCategory !in categories)selectedCategory="Lainnya"

        lateinit var merchantField:ReceiptlyUi.FormField
        lateinit var dateField:ReceiptlyUi.FormField
        lateinit var totalField:ReceiptlyUi.FormField
        lateinit var notesField:ReceiptlyUi.FormField

        surfaceCard(b,R.color.surface,R.color.outline,20,16,14,14){metaCard->
            merchantField=formField(
                metaCard,
                getString(R.string.ui_text_126),
                restoredMerchant?:existing?.merchant?:parsed?.merchant.orEmpty(),
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
                imeOptions=EditorInfo.IME_ACTION_NEXT,
                boxBgColorRes=R.color.card,
                gapDp=10
            )
            val dateRow=horizontal().apply{gravity=Gravity.CENTER_VERTICAL}
            dateField=formField(
                metaCard,
                getString(R.string.ui_text_125),
                restoredDate?:existing?.date?:parsed?.date.orEmpty(),
                InputType.TYPE_CLASS_TEXT,
                imeOptions=EditorInfo.IME_ACTION_NEXT,
                boxBgColorRes=R.color.card,
                gapDp=0,
                addToContainer=false
            )
            dateRow.addView(dateField.layout,LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=dp(8)})
            dateRow.addView(compactIconButton(R.drawable.ic_calendar,R.color.accent_gold,R.color.card,R.color.outline,getString(R.string.review_date_pick)){
                val baseDate=ReceiptLogic.date(dateField.text())?.let{runCatching{LocalDate.parse(it)}.getOrNull()}?:LocalDate.now()
                DatePickerDialog(this,{_,y,m,d->
                    dateField.edit.setText(LocalDate.of(y,m+1,d).toString())
                    reviewDirty=true
                },baseDate.year,baseDate.monthValue-1,baseDate.dayOfMonth).show()
            })
            add(metaCard,dateRow,10)

            totalField=formField(
                metaCard,
                getString(R.string.ui_text_124),
                restoredTotal?:existing?.total?.toString()?:(parsed?.total?:derivedTotal)?.toString().orEmpty(),
                InputType.TYPE_CLASS_NUMBER,
                imeOptions=EditorInfo.IME_ACTION_NEXT,
                boxBgColorRes=R.color.card,
                gapDp=10
            )

            val catCard=tappableCard(14,R.color.card,R.color.outline,1){}
            val catRow=horizontal().apply{setPadding(dp(14),dp(12),dp(12),dp(12))}
            val catCol=column()
            catCol.addView(label(getString(R.string.review_category_label),11,true,R.color.muted).apply{setPadding(0,0,0,dp(1))})
            val catValueLabel=label(selectedCategory,15,true).apply{setPadding(0,0,0,0)}
            catCol.addView(catValueLabel)
            catRow.addView(catCol,LinearLayout.LayoutParams(0,-2,1f))
            catRow.addView(ImageView(this).apply{
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList=ColorStateList.valueOf(c(R.color.muted))
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },LinearLayout.LayoutParams(dp(18),dp(18)))
            catCard.addView(catRow,FrameLayout.LayoutParams(-1,-2))
            catCard.setOnClickListener{
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.review_category_label))
                    .setSingleChoiceItems(categories.toTypedArray(),categories.indexOf(selectedCategory).coerceAtLeast(0)){dialog,which->
                        selectedCategory=categories[which]
                        catValueLabel.text=selectedCategory
                        reviewDirty=true
                        dialog.dismiss()
                    }
                    .setNegativeButton(getString(R.string.ui_text_183),null)
                    .show()
            }
            add(metaCard,catCard,10)

            notesField=formField(
                metaCard,
                getString(R.string.ui_text_123),
                restoredNotes?:existing?.notes.orEmpty(),
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                imeOptions=EditorInfo.IME_ACTION_DONE,
                boxBgColorRes=R.color.card,
                gapDp=0
            )
        }

        if(derivedTotal!=null){
            note(b,getString(R.string.review_ocr_derived_total,money(derivedTotal)))
        }

        // 3. Concise OCR uncertainty, detected metadata, and reconciliation warnings
        if(parsed!=null){
            val warnings=mutableListOf<String>()
            if(parsed.merchant.isBlank()){
                warnings.add(getString(R.string.review_ocr_missing_merchant))
            }else if(parsed.merchantUncertain){
                warnings.add(getString(R.string.review_ocr_uncertain_merchant))
            }
            if(parsed.ambiguousDates.size>1){
                warnings.add(getString(R.string.review_ocr_ambiguous_dates,parsed.ambiguousDates.joinToString(" / ")))
            }else if(parsed.date==null){
                warnings.add(getString(R.string.review_ocr_missing_date))
            }
            if(parsed.ambiguousTotals.size>1){
                warnings.add(getString(R.string.review_ocr_ambiguous_totals,parsed.ambiguousTotals.joinToString(" / ",transform=::money)))
            }else if(parsed.total==null && derivedTotal==null){
                warnings.add(getString(R.string.review_ocr_missing_total))
            }
            if(parsed.items.isEmpty()){
                warnings.add(getString(R.string.review_ocr_no_items))
            }else{
                val derivedCount=parsed.items.count{it.amount==null && it.derivedAmount!=null}
                val incompleteCount=parsed.items.count{
                    it.quantityMilli==null || it.unit.isNullOrBlank() || (it.amount==null && it.derivedAmount==null)
                }
                if(derivedCount>0){
                    warnings.add(getString(R.string.review_ocr_derived_items_note,derivedCount))
                }
                if(incompleteCount>0){
                    warnings.add(getString(R.string.review_ocr_incomplete_items_note,incompleteCount))
                }
            }

            if(warnings.isNotEmpty()){
                statusBanner(
                    b,
                    R.drawable.ic_warning,
                    R.color.accent_gold,
                    R.color.gold,
                    getString(R.string.review_ocr_uncertainty_title),
                    warnings.joinToString("\n• ",prefix="• ")
                )
            }else{
                statusBanner(
                    b,
                    R.drawable.ic_info,
                    R.color.accent_gold,
                    R.color.gold,
                    getString(R.string.review_ocr_banner_title),
                    getString(R.string.review_ocr_banner_desc)
                )
            }

            val metaHints=mutableListOf<String>()
            parsed.subtotal?.let{metaHints.add(getString(R.string.review_meta_subtotal, money(it)))}
            parsed.taxOrFee?.let{metaHints.add(getString(R.string.review_meta_tax_fee, money(it)))}
            parsed.discount?.let{metaHints.add(getString(R.string.review_meta_discount, money(it)))}
            parsed.paid?.let{metaHints.add(getString(R.string.review_meta_cash, money(it)))}
            parsed.change?.let{metaHints.add(getString(R.string.review_meta_change, money(it)))}
            if(metaHints.isNotEmpty()){
                surfaceCard(b,R.color.surface,R.color.outline,16,14,12,12){hintBox->
                    add(hintBox,eyebrowText(getString(R.string.review_ocr_meta_eyebrow),R.color.accent_gold),2)
                    hintBox.addView(label(metaHints.joinToString(" · "),12,false,R.color.muted))
                }
            }
        }else if(raw.isNotBlank() && existing==null){
            statusBanner(
                b,
                R.drawable.ic_info,
                R.color.accent_gold,
                R.color.gold,
                getString(R.string.review_ocr_banner_title),
                getString(R.string.review_ocr_banner_desc)
            )
        }

        // 4. Editable receipt items
        val itemsHeaderRow=horizontal()
        itemsHeaderRow.addView(sectionHeading(getString(R.string.ui_text_122)),LinearLayout.LayoutParams(0,-2,1f))
        val fields=mutableListOf<ReviewItemFields>()
        val reconcileBox=column()
        val holder=column()

        fun updateReconciliation(){
            reconcileBox.removeAllViews()
            if(fields.isEmpty())return
            val parsedAmounts=fields.mapNotNull{ReceiptLogic.money(it.amountField.text())}
            val itemSum=parsedAmounts.sum()
            val receiptTotal=ReceiptLogic.money(totalField.text())
            if(receiptTotal!=null){
                if(itemSum!=receiptTotal){
                    val diff=kotlin.math.abs(receiptTotal-itemSum)
                    statusBanner(
                        reconcileBox,
                        R.drawable.ic_warning,
                        R.color.accent_gold,
                        R.color.gold,
                        getString(R.string.review_reconcile_mismatch_amount, money(diff)),
                        getString(R.string.review_reconcile_mismatch_desc,money(itemSum),money(receiptTotal))
                    )
                }else{
                    statusBanner(
                        reconcileBox,
                        R.drawable.ic_check,
                        R.color.accent_mint,
                        R.color.mint,
                        getString(R.string.review_reconcile_ok_title),
                        getString(R.string.review_reconcile_ok_desc,fields.size,money(itemSum))
                    )
                }
            }
        }

        fun renumberItems(){
            fields.forEachIndexed{i,item->
                item.indexLabel.text=getString(R.string.review_item_header_fmt,i+1)
            }
        }

        fun addItem(seed:DraftItemSeed){
            val cardBox=surfaceCard(holder,R.color.surface,R.color.outline,18,14,12,10){}
            val topRow=horizontal()
            val indexLabel=label(getString(R.string.review_item_header_fmt,fields.size+1),13,true,R.color.muted)
            val statusBadge=pillBadge(getString(R.string.review_item_unverified),R.color.accent_gold,R.color.gold)
            topRow.addView(indexLabel,LinearLayout.LayoutParams(-2,-2).apply{marginEnd=dp(8)})
            topRow.addView(statusBadge,LinearLayout.LayoutParams(-2,-2))
            topRow.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
            val removeBtn=compactIconButton(R.drawable.ic_delete,R.color.accent_coral,R.color.elevated,R.color.outline,getString(R.string.review_item_remove_desc)){}
            topRow.addView(removeBtn)
            add(cardBox,topRow,8)

            val nameField=formField(cardBox,getString(R.string.ui_text_31),seed.name,InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS,boxBgColorRes=R.color.card,gapDp=8)

            val metricsRow=horizontal().apply{gravity=Gravity.TOP}
            val qtyField=formField(cardBox,getString(R.string.ui_text_78),seed.quantity,InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,boxBgColorRes=R.color.card,gapDp=0,addToContainer=false)
            val unitField=formField(cardBox,getString(R.string.ui_text_77),seed.unit,InputType.TYPE_CLASS_TEXT,boxBgColorRes=R.color.card,gapDp=0,addToContainer=false)
            metricsRow.addView(qtyField.layout,LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=dp(6)})
            metricsRow.addView(unitField.layout,LinearLayout.LayoutParams(0,-2,1f))
            add(cardBox,metricsRow,8)
            val amountField=formField(cardBox,getString(R.string.ui_text_30),seed.amount,InputType.TYPE_CLASS_NUMBER,boxBgColorRes=R.color.card,gapDp=6)

            val unitPriceHintView=label("",12,false,R.color.muted)
            add(cardBox,unitPriceHintView,2)

            val verifyCheck=CheckBox(this).apply{
                text=getString(R.string.review_item_verify_cb)
                textSize=12f
                setTextColor(c(R.color.muted))
                buttonTintList=ColorStateList.valueOf(c(R.color.mint))
                isChecked=seed.verified
            }
            cardBox.addView(verifyCheck)

            val rowObj=ReviewItemFields(
                seed.existingItemId,cardBox,indexLabel,statusBadge,nameField,qtyField,unitField,amountField,
                unitPriceHintView,verifyCheck,seed.unitPriceHint,seed.userToggledVerify,seed.isDerivedAmount
            )
            fields.add(rowObj)

            var programmaticVerifyUpdate=false
            fun refreshItemMeta(){
                val nOk=nameField.text().isNotBlank()
                val qText=qtyField.text()
                val qVal=if(qText.isBlank())null else ReceiptLogic.quantity(qText)
                val uVal=unitField.text()
                val aVal=ReceiptLogic.money(amountField.text())
                val complete=nOk && qVal!=null && qVal>0L && uVal.isNotBlank() && aVal!=null

                programmaticVerifyUpdate=true
                if(!complete){
                    verifyCheck.isEnabled=false
                    verifyCheck.isChecked=false
                    statusBadge.text=getString(R.string.review_item_unverified)
                    statusBadge.setTextColor(c(R.color.accent_gold))
                    (statusBadge.background as? GradientDrawable)?.setColor(tinted(R.color.gold,36))
                }else{
                    verifyCheck.isEnabled=true
                    if(!rowObj.userToggledVerify && !rowObj.isDerivedAmount){
                        verifyCheck.isChecked=true
                    }
                    if(verifyCheck.isChecked){
                        statusBadge.text=getString(R.string.review_item_verified)
                        statusBadge.setTextColor(c(R.color.accent_mint))
                        (statusBadge.background as? GradientDrawable)?.setColor(tinted(R.color.mint,36))
                    }else if(rowObj.isDerivedAmount){
                        statusBadge.text=getString(R.string.review_item_derived_badge)
                        statusBadge.setTextColor(c(R.color.accent_gold))
                        (statusBadge.background as? GradientDrawable)?.setColor(tinted(R.color.gold,36))
                    }else{
                        statusBadge.text=getString(R.string.review_item_not_radar)
                        statusBadge.setTextColor(c(R.color.muted))
                        (statusBadge.background as? GradientDrawable)?.setColor(tinted(R.color.outline,64))
                    }
                }
                programmaticVerifyUpdate=false

                val derivedPerUnit=if(qVal!=null && qVal>0L && aVal!=null && uVal.isNotBlank()){
                    runCatching{
                        BigDecimal.valueOf(aVal).multiply(BigDecimal.valueOf(1000))
                            .divide(BigDecimal.valueOf(qVal),0,RoundingMode.HALF_UP).longValueExact()
                    }.getOrNull()
                }else null

                val hintParts=mutableListOf<String>()
                if(rowObj.isDerivedAmount && aVal!=null && qVal!=null && rowObj.unitPriceHint!=null){
                    hintParts.add(getString(R.string.review_item_derived_hint,money(aVal),qty(qVal),money(rowObj.unitPriceHint)))
                }else if(derivedPerUnit!=null && derivedPerUnit!=rowObj.unitPriceHint){
                    hintParts.add(getString(R.string.review_item_unit_price_approx,money(derivedPerUnit),uVal))
                }else if(qText.isBlank() && aVal!=null && nOk){
                    hintParts.add(getString(R.string.review_item_qty_missing_hint))
                }
                if(!rowObj.isDerivedAmount && rowObj.unitPriceHint!=null){
                    hintParts.add(getString(R.string.review_item_printed_price_hint,money(rowObj.unitPriceHint)))
                }
                unitPriceHintView.text=hintParts.joinToString(" · ")
                unitPriceHintView.visibility=if(hintParts.isEmpty())View.GONE else View.VISIBLE
            }

            verifyCheck.setOnCheckedChangeListener{_,_->
                if(!programmaticVerifyUpdate){
                    rowObj.userToggledVerify=true
                    reviewDirty=true
                    refreshItemMeta()
                }
            }

            val watcher=object:TextWatcher{
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){
                    reviewDirty=true
                    refreshItemMeta()
                    updateReconciliation()
                }
                override fun afterTextChanged(s:Editable?){}
            }
            val amountWatcher=object:TextWatcher{
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){
                    rowObj.isDerivedAmount=false
                    reviewDirty=true
                    refreshItemMeta()
                    updateReconciliation()
                }
                override fun afterTextChanged(s:Editable?){}
            }
            nameField.edit.addTextChangedListener(watcher)
            qtyField.edit.addTextChangedListener(watcher)
            unitField.edit.addTextChangedListener(watcher)
            amountField.edit.addTextChangedListener(amountWatcher)

            removeBtn.setOnClickListener{
                fields.remove(rowObj)
                holder.removeView(cardBox)
                reviewDirty=true
                renumberItems()
                updateReconciliation()
            }

            refreshItemMeta()
        }

        val addItemBtn=outlinedButton(getString(R.string.ui_text_120),R.color.accent_gold,R.color.accent_gold){
            if(fields.size<100){
                reviewDirty=true
                addItem(DraftItemSeed(unit="pcs",verified=false))
                updateReconciliation()
            }
        }.apply{
            minimumHeight=dp(40)
            minHeight=dp(40)
            textSize=12f
            setPadding(dp(12),0,dp(12),0)
        }
        itemsHeaderRow.addView(addItemBtn)
        add(b,itemsHeaderRow,4)
        note(b,getString(R.string.ui_text_121))
        add(b,reconcileBox,0)
        add(b,holder,6)

        if(restoredItems!=null){
            restoredItems.forEach(::addItem)
        }else if(existing!=null){
            data?.items?.get(existing.id).orEmpty().forEach{
                addItem(
                    DraftItemSeed(
                        existingItemId=it.id,
                        name=it.name,
                        quantity=if(it.quantityMilli>0L)qty(it.quantityMilli) else "",
                        unit=it.unit.ifBlank{"pcs"},
                        amount=it.amount.toString(),
                        verified=it.verified,
                        userToggledVerify=!it.verified && it.quantityMilli>0L
                    )
                )
            }
        }else{
            parsed?.items?.forEach{
                val isDerived=it.amount==null && it.derivedAmount!=null
                val effectiveAmount=it.amount?:it.derivedAmount
                addItem(
                    DraftItemSeed(
                        name=it.name,
                        quantity=it.quantityMilli?.let(::qty).orEmpty(),
                        unit=it.unit.orEmpty(),
                        amount=effectiveAmount?.toString().orEmpty(),
                        unitPriceHint=it.unitPrice,
                        verified=false,
                        userToggledVerify=true,
                        isDerivedAmount=isDerived
                    )
                )
            }
        }

        val metaWatcher=object:TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){
                reviewDirty=true
                updateReconciliation()
            }
            override fun afterTextChanged(s:Editable?){}
        }
        merchantField.edit.addTextChangedListener(metaWatcher)
        dateField.edit.addTextChangedListener(metaWatcher)
        totalField.edit.addTextChangedListener(metaWatcher)
        notesField.edit.addTextChangedListener(metaWatcher)
        updateReconciliation()

        reviewDraftSnapshotProvider={
            JSONObject().apply{
                put("existingId",existing?.id.orEmpty())
                put("raw",raw)
                put("photoPath",draftPhoto?.absolutePath.orEmpty())
                put("photoRemoved",photoRemoved)
                put("merchant",merchantField.text())
                put("date",dateField.text())
                put("total",totalField.text())
                put("derivedTotal",derivedTotal)
                put("category",selectedCategory)
                put("notes",notesField.text())
                put("dirty",reviewDirty)
                put("items",JSONArray().apply{
                    fields.forEach{f->
                        put(JSONObject().apply{
                            put("existingItemId",f.existingItemId.orEmpty())
                            put("name",f.nameField.text())
                            put("qty",f.qtyField.text())
                            put("unit",f.unitField.text())
                            put("amount",f.amountField.text())
                            put("unitPriceHint",f.unitPriceHint)
                            put("verified",f.verifyCheck.isChecked)
                            put("userToggledVerify",f.userToggledVerify)
                            put("isDerivedAmount",f.isDerivedAmount)
                        })
                    }
                })
            }.toString()
        }

        // 5. Raw OCR text access
        if(raw.isNotBlank()){
            add(b,outlinedButton(getString(R.string.ui_text_119),R.color.outline,R.color.text,R.drawable.ic_text){
                showRawTextDialog(getString(R.string.ui_text_140),raw)
            },10)
        }

        // 6. Explicit save
        lateinit var saveBtn:MaterialButton
        saveBtn=primaryButton(getString(R.string.ui_text_118),R.color.gold){
            if(busy||scanBusy)return@primaryButton
            var valid=true
            val n=merchantField.text()
            val dt=ReceiptLogic.date(dateField.text())
            val t=ReceiptLogic.money(totalField.text())
            if(n.isBlank()){
                merchantField.setError(getString(R.string.review_err_merchant_required))
                valid=false
            }
            if(dt==null){
                dateField.setError(getString(R.string.review_err_date_format))
                valid=false
            }
            if(t==null){
                totalField.setError(getString(R.string.review_err_total_invalid))
                valid=false
            }

            val items=mutableListOf<ReceiptItem>()
            for(f in fields){
                val itemName=f.nameField.text()
                val qText=f.qtyField.text()
                val uText=f.unitField.text()
                val aText=f.amountField.text()
                if(itemName.isBlank()){
                    f.nameField.setError(getString(R.string.review_err_item_name_required))
                    valid=false
                }
                val a=ReceiptLogic.money(aText)
                if(a==null){
                    f.amountField.setError(getString(R.string.review_err_item_amount_invalid))
                    valid=false
                }
                val q=if(qText.isBlank())null else ReceiptLogic.quantity(qText)
                if(qText.isNotBlank() && q==null){
                    f.qtyField.setError(getString(R.string.review_err_item_qty_invalid))
                    valid=false
                }
                if(q!=null && uText.isBlank()){
                    f.unitField.setError(getString(R.string.review_err_item_unit_required))
                    valid=false
                }
                if(itemName.isNotBlank() && a!=null && (qText.isBlank() || (q!=null && uText.isNotBlank()))){
                    val isComplete=q!=null && q>0L && uText.isNotBlank()
                    val verifiedItem=isComplete && f.verifyCheck.isChecked
                    items.add(ReceiptItem().apply{
                        id=f.existingItemId?:newId()
                        this.owner=owner
                        name=itemName
                        quantityMilli=q?:0L
                        unit=uText.ifBlank{"pcs"}
                        amount=a
                        verified=verifiedItem
                    })
                }
            }
            if(!valid||dt==null||t==null){
                message(getString(R.string.ui_text_117))
                return@primaryButton
            }

            val r=Receipt().apply{
                id=existing?.id?:newId()
                this.owner=owner
                merchant=n
                date=dt
                total=t
                category=selectedCategory
                notes=notesField.text()
                this.raw=raw
                image=if(photoRemoved)"" else existing?.image.orEmpty()
                favorite=existing?.favorite?:false
                created=existing?.created?:System.currentTimeMillis()
            }
            items.forEach{it.receiptId=r.id}

            val performSave={
                saveBtn.isEnabled=false
                val tempPhoto=draftPhoto
                mutate({it.saveReceipt(r,items,tempPhoto)},{
                    draftPhoto=null
                    reviewDraftSnapshotProvider=null
                    reviewDirty=false
                    receiptDetail(r.id)
                },{
                    saveBtn.isEnabled=true
                })
            }

            val checkMismatchThenSave={
                if(items.isNotEmpty() && items.sumOf{it.amount}!=t){
                    MaterialAlertDialogBuilder(this)
                        .setTitle(getString(R.string.ui_text_116))
                        .setMessage(getString(R.string.ui_text_115))
                        .setNegativeButton(getString(R.string.ui_text_56),null)
                        .setPositiveButton(getString(R.string.ui_text_55)){_,_->performSave()}
                        .show()
                }else{
                    performSave()
                }
            }

            val hasDuplicate=existing==null && data?.receipts?.any{
                ReceiptLogic.normalize(it.merchant)==ReceiptLogic.normalize(n) && it.date==dt && it.total==t
            }==true
            if(hasDuplicate){
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.review_duplicate_title))
                    .setMessage(getString(R.string.review_duplicate_desc))
                    .setNegativeButton(getString(R.string.ui_text_183),null)
                    .setPositiveButton(getString(R.string.review_duplicate_save)){_,_->checkMismatchThenSave()}
                    .show()
            }else{
                checkMismatchThenSave()
            }
        }
        add(b,saveBtn,12)
    }
    private fun shopping(){shoppingCoordinator.renderShoppingHome()}
    private fun priceRadar(){priceRadarCoordinator.openPriceRadar()}
    private fun chooseBasket(r:Receipt){reconciliationCoordinator.openBasketPickerForReceipt(r)}
    private fun bills(){splitCoordinator.renderBillsHistory()}
    private fun splitEditor(r:Receipt?){if(r!=null)splitCoordinator.startFromReceipt(r,fromReceiptDetail=true) else splitCoordinator.startManual()}
    private fun profile(){
        page="profile"
        val b=frame(getString(R.string.ui_text_9),getString(R.string.profile_subtitle),true)
        val user=auth?.currentUser
        surfaceCard(b,R.color.surface,R.color.outline,20,16,14,16){accountCard->
            val headerRow=horizontal()
            headerRow.addView(
                tile(
                    R.drawable.ic_profile,
                    if(preview)R.color.accent_gold else R.color.accent_mint,
                    if(preview)R.color.gold else R.color.mint,
                    44,
                    22
                ),
                LinearLayout.LayoutParams(dp(44),dp(44)).apply{marginEnd=dp(12)}
            )
            val infoCol=column()
            if(preview){
                infoCol.addView(devBadge(),LinearLayout.LayoutParams(-2,-2))
                infoCol.addView(label(getString(R.string.profile_development_workspace),18,true).apply{setPadding(0,dp(4),0,dp(2))})
            }else{
                infoCol.addView(pillBadge(getString(R.string.profile_account_badge),R.color.accent_mint,R.color.mint),LinearLayout.LayoutParams(-2,-2))
                val emailText=user?.email?.takeIf{it.isNotBlank()}?:getString(R.string.profile_account_badge)
                infoCol.addView(label(emailText,17,true).apply{
                    maxLines=1
                    ellipsize=TextUtils.TruncateAt.END
                    setPadding(0,dp(4),0,dp(2))
                })
                user?.displayName?.takeIf{it.isNotBlank()}?.let{name->
                    infoCol.addView(label(name,13,false,R.color.muted).apply{setPadding(0,0,0,dp(2))})
                }
            }
            headerRow.addView(infoCol,LinearLayout.LayoutParams(0,-2,1f))
            add(accountCard,headerRow,8)
            add(
                accountCard,
                label(
                    if(preview)getString(R.string.profile_dev_desc) else getString(R.string.profile_account_desc),
                    12,
                    false,
                    R.color.muted
                ),
                0
            )
        }
        section(b,getString(R.string.ui_text_6))
        val currentMode=getSharedPreferences("appearance",MODE_PRIVATE).getInt("mode",AppCompatDelegate.MODE_NIGHT_YES)
        val themeOptions=listOf(
            Triple(AppCompatDelegate.MODE_NIGHT_YES,R.drawable.ic_dark_mode,Pair(getString(R.string.ui_text_5),getString(R.string.profile_theme_dark_desc))),
            Triple(AppCompatDelegate.MODE_NIGHT_NO,R.drawable.ic_light_mode,Pair(getString(R.string.ui_text_4),getString(R.string.profile_theme_light_desc))),
            Triple(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,R.drawable.ic_system_mode,Pair(getString(R.string.ui_text_3),getString(R.string.profile_theme_system_desc)))
        )
        themeOptions.forEach{(mode,iconRes,labels)->
            val selected=currentMode==mode
            val optionCard=tappableCard(
                16,
                if(selected)R.color.card else R.color.surface,
                if(selected)R.color.accent_gold else R.color.outline,
                if(selected)2 else 1
            ){if(!busy)theme(mode)}
            optionCard.contentDescription=if(selected) getString(R.string.profile_selection_description, labels.first, getString(R.string.profile_selected)) else labels.first
            val row=horizontal().apply{
                setPadding(dp(14),dp(12),dp(14),dp(12))
                minimumHeight=dp(60)
            }
            row.addView(
                tile(
                    iconRes,
                    if(selected)R.color.accent_gold else R.color.muted,
                    if(selected)R.color.gold else R.color.elevated,
                    38,
                    20
                ),
                LinearLayout.LayoutParams(dp(38),dp(38)).apply{marginEnd=dp(12)}
            )
            val textCol=column()
            textCol.addView(label(labels.first,15,true,if(selected)R.color.text else R.color.text).apply{setPadding(0,0,0,dp(1))})
            textCol.addView(label(labels.second,12,false,R.color.muted).apply{setPadding(0,0,0,0)})
            row.addView(textCol,LinearLayout.LayoutParams(0,-2,1f))
            if(selected){
                row.addView(
                    pillBadge(getString(R.string.profile_selected),R.color.accent_gold,R.color.gold),
                    LinearLayout.LayoutParams(-2,-2).apply{marginEnd=dp(6)}
                )
                row.addView(
                    ImageView(this).apply{
                        setImageResource(R.drawable.ic_check)
                        imageTintList=ColorStateList.valueOf(c(R.color.accent_gold))
                        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    LinearLayout.LayoutParams(dp(20),dp(20))
                )
            }
            optionCard.addView(row,FrameLayout.LayoutParams(-1,-2))
            add(b,optionCard,8)
        }
        b.addView(View(this).apply{importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(-1,dp(8)))
        section(b,getString(R.string.ui_text_2))
        surfaceCard(b,R.color.surface,R.color.outline,18,16,14,16){privacyCard->
            val row=horizontal().apply{gravity=Gravity.TOP}
            row.addView(
                tile(R.drawable.ic_info,R.color.accent_lavender,R.color.lavender,36,18),
                LinearLayout.LayoutParams(dp(36),dp(36)).apply{marginEnd=dp(12)}
            )
            val col=column()
            col.addView(label(getString(R.string.profile_storage_title),14,true).apply{setPadding(0,0,0,dp(2))})
            col.addView(label(getString(R.string.ui_text_7),12,false,R.color.muted))
            col.addView(label(getString(R.string.ui_text_1),12,false,R.color.muted))
            row.addView(col,LinearLayout.LayoutParams(0,-2,1f))
            privacyCard.addView(row)
        }
        val logoutLabel=getString(if(preview) R.string.profile_exit_workspace else R.string.profile_exit_account)
        val logoutTitle=if(preview)getString(R.string.profile_logout_dev_title) else getString(R.string.profile_logout_title)
        add(b,destructiveButton(logoutLabel,R.drawable.ic_logout){
            if(!busy){
                MaterialAlertDialogBuilder(this)
                    .setTitle(logoutTitle)
                    .setMessage(getString(R.string.profile_logout_confirm_desc))
                    .setNegativeButton(getString(R.string.ui_text_183),null)
                    .setPositiveButton(getString(R.string.profile_logout_confirm_btn)){_,_->
                        closeWorkspace()
                        auth?.signOut()
                        authError=null
                        authSuccess=null
                        login("login")
                    }
                    .show()
            }
        },8)
    }
    private fun theme(mode:Int){
        getSharedPreferences("appearance",MODE_PRIVATE).edit().putInt("mode",mode).apply()
        reopenProfile=true
        AppCompatDelegate.setDefaultNightMode(mode)
        content.post{
            if(!isDestroyed && !isFinishing && page=="profile"){
                reopenProfile=false
                profile()
            }
        }
    }
}
