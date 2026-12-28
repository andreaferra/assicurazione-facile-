package it.andrea.polizzalinear

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.hasErrorText
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import org.hamcrest.Matchers.containsString
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/** Prove su Android vero o emulato: schermate, archivio, PDF e notifiche. */
@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule
    val permission: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var store: Store
    private val files = LocalFiles(context, Policy.DEFAULT_ID)

    @Before
    fun clean() {
        context.getSharedPreferences("impostazioni", Context.MODE_PRIVATE).edit().clear().commit()
        files.deleteAll()
        store = Store(context)
    }

    @Test
    fun compilaLaPolizzaDaiDatiDelPdf() {
        val pdf = samplePdf()
        files.saveDocument("2026-01-10 polizza.pdf", pdf)
        store.addDocument(Policy.DEFAULT_ID, "m-1", 1L, PolicyReader.read(files.pdfText(pdf).orEmpty()))

        ActivityScenario.launch(MainActivity::class.java).use {
            screenshot("1-elenco")
            onView(withText("Vedi e modifica i dati")).perform(scrollTo(), click())
            onView(withText("Letti dai PDF, da controllare")).perform(scrollTo())
            screenshot("2-dati-letti")
            onView(withText("Inserisci nei campi")).perform(scrollTo(), click())
            field("Scadenza", "15-01")
            onView(withText("Salva")).perform(click())
            onView(withContentDescription("Scadenza")).check(matches(hasErrorText("Usa il formato gg/mm/aaaa")))
            field("Scadenza", "15/01/2027")
            field("Link o percorso", "Documenti/Auto")
            onView(withText(containsString("Il mio Drive/Documenti/Auto"))).perform(scrollTo())
            screenshot("3-polizza")
            onView(withText("Salva")).perform(click())
            onView(withContentDescription("Targa AB123CD")).perform(scrollTo())
        }
        val saved = store.policies.single()
        assertEquals("AB123CD", saved.plate)
        assertEquals("ROSSI MARIO", saved.holder)
        assertEquals("1234567890", saved.number)
        assertEquals("15/01/2027", saved.endDate)
        assertEquals("sinistri@linear.it", saved.claimsEmail)
        assertEquals(listOf("Documenti", "Auto"), saved.drivePath)
    }

    @Test
    fun rileggeIPdfDopoUnAggiornamento() {
        files.saveDocument("2026-01-10 polizza.pdf", samplePdf())
        store.addDocument(Policy.DEFAULT_ID, "m-1", 1L, PolicyData(mapOf(PolicyData.HOLDER to "ROSSI MARIO DATA", PolicyData.VEHICLE to "x")))
        store.savePolicy(Policy.DEFAULT.copy(number = "1234567890", holder = "ROSSI MARIO DATA", plate = "ZZ999ZZ"))
        assertTrue(kotlinx.coroutines.runBlocking { SyncRunner.rereadIfNeeded(context) })
        val policy = store.policies.single()
        assertEquals("ROSSI MARIO", policy.holder)
        assertEquals("15/01/2027", policy.endDate)
        assertEquals("Un dato scritto a mano non cambia", "ZZ999ZZ", policy.plate)
        assertTrue(!kotlinx.coroutines.runBlocking { SyncRunner.rereadIfNeeded(context) })
    }

    @Test
    fun conIlBloccoMostraIDatiSoloDopoIlPin() {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        store.lockEnabled = true
        AppLock.lock()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue("Senza blocco schermo non si resta chiusi fuori", contentVisible(scenario))
        }
        shell("locksettings set-pin 1234")
        try {
            AppLock.lock()
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                Thread.sleep(3000)
                assertTrue("I dati devono essere nascosti", !contentVisible(scenario))
                screenshot("a-blocco")
                shell("input text 1234")
                shell("input keyevent 66")
                val limit = System.currentTimeMillis() + 15_000
                while (!contentVisible(scenario) && System.currentTimeMillis() < limit) Thread.sleep(500)
                assertTrue("Il PIN deve sbloccare", contentVisible(scenario))
            }
        } finally {
            shell("locksettings clear --old 1234")
            store.lockEnabled = false
        }
    }

    private fun contentVisible(scenario: ActivityScenario<MainActivity>): Boolean {
        var visible = false
        scenario.onActivity {
            visible = it.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0).visibility == android.view.View.VISIBLE
        }
        return visible
    }

    private fun shell(command: String) {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        android.os.ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    @Test
    fun ilWidgetApreWhereAreUOIlPlayStore() {
        val density = context.resources.displayMetrics.density
        lateinit var widget: android.view.View
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            widget = EmergencyWidget.views(context).apply(context, android.widget.FrameLayout(context))
            val width = android.view.View.MeasureSpec.makeMeasureSpec((330 * density).toInt(), android.view.View.MeasureSpec.EXACTLY)
            val height = android.view.View.MeasureSpec.makeMeasureSpec((66 * density).toInt(), android.view.View.MeasureSpec.EXACTLY)
            widget.measure(width, height)
            widget.layout(0, 0, widget.measuredWidth, widget.measuredHeight)
        }
        assertTrue(widget.findViewById<android.view.View>(R.id.where_are_u).hasOnClickListeners())
        assertTrue(widget.findViewById<android.view.View>(R.id.chiama_112).hasOnClickListeners())
        val image = Bitmap.createBitmap(widget.width, widget.height, Bitmap.Config.ARGB_8888)
        widget.draw(android.graphics.Canvas(image))
        save("b-widget", image)

        // Sull'emulatore Where ARE U non c'è: si apre la pagina dell'app ufficiale.
        assertTrue(!Emergency.isWhereAreUInstalled(context))
        assertEquals("https://play.google.com/store/apps/details?id=it.Beta80Group.whereareu", Emergency.whereAreU(context).dataString)
        assertEquals("tel:112", Emergency.call112().dataString)
        val providers = android.appwidget.AppWidgetManager.getInstance(context).installedProviders
        assertTrue(providers.any { it.provider.className == EmergencyWidget::class.java.name })
    }

    @Test
    fun trovaLaPosizioneELaInserisceNellaDenuncia() {
        if (android.os.Build.VERSION.SDK_INT < 31) return
        val manager = context.getSystemService(android.location.LocationManager::class.java)
        shell("appops set ${context.packageName} android:mock_location allow")
        shell("cmd location set-location-enabled true")
        val gps = android.location.LocationManager.GPS_PROVIDER
        manager.addTestProvider(gps, android.location.provider.ProviderProperties.Builder().build())
        manager.setTestProviderEnabled(gps, true)
        try {
            val intent = Intent(context, ClaimActivity::class.java).putExtra(PolicyActivity.EXTRA_ID, Policy.DEFAULT_ID)
            ActivityScenario.launch<ClaimActivity>(intent).use { scenario ->
                onView(withText("Trova la mia posizione")).perform(scrollTo(), click())
                val limit = System.currentTimeMillis() + 25_000
                var shown = false
                while (!shown && System.currentTimeMillis() < limit) {
                    manager.setTestProviderLocation(gps, android.location.Location(gps).apply {
                        latitude = 45.58451
                        longitude = 9.2744
                        accuracy = 1f
                        time = System.currentTimeMillis()
                        elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
                    })
                    Thread.sleep(500)
                    scenario.onActivity { activity ->
                        val found = ArrayList<android.view.View>()
                        activity.window.decorView.findViewsWithText(found, "45.58451, 9.27440", android.view.View.FIND_VIEWS_WITH_TEXT)
                        shown = found.isNotEmpty()
                    }
                }
                assertTrue("Posizione non mostrata", shown)
                onView(withText("Usa come luogo dell'incidente")).perform(scrollTo())
                screenshot("c-posizione")
                onView(withText("Usa come luogo dell'incidente")).perform(click())
            }
            assertTrue("45.58451, 9.27440" in store.claim(Policy.DEFAULT_ID)[ClaimField.PLACE])
        } finally {
            manager.removeTestProvider(gps)
        }
    }

    @Test
    fun conIlBloccoLaNotificaNascondeIDettagli() {
        store.lockEnabled = true
        val message = Communication("m9", Policy.DEFAULT_ID, "Avviso", 1L, "Paga 67,67 € entro il 10/01/2027.", emptyList())
        Alerts.send(context, Policy.DEFAULT, PolicyResult(1, listOf(message), emptyList(), setOf("m9")))
        Thread.sleep(1000)
        val manager = context.getSystemService(NotificationManager::class.java)
        val shown = manager.activeNotifications.single { it.tag == "m9" }.notification.extras
        manager.cancelAll()
        store.lockEnabled = false
        val text = listOf("android.title", "android.text", "android.bigText").joinToString { shown.getCharSequence(it).toString() }
        assertTrue(text, "67,67" !in text && "Avviso" !in text && "Novità" in text)
    }

    @Test
    fun avvisaSeLaPolizzaEsisteGia() {
        store.savePolicy(Policy.DEFAULT.copy(number = "1234567890"))
        ActivityScenario.launch(PolicyActivity::class.java).use {
            field("Nome", "Doppia")
            field("Numero polizza", "1234567890")
            field("Mittente (dominio o indirizzo)", "linear.it")
            onView(withText("Salva")).perform(click())
            onView(withText("Hai già questa polizza")).check(matches(androidx.test.espresso.matcher.ViewMatchers.isDisplayed()))
            onView(withText("Annulla")).perform(click())
        }
        assertEquals(1, store.policies.size)
    }

    @Test
    fun mostraIDatiImportanti() {
        store.savePolicy(Policy.DEFAULT.copy(
            number = "1234567890", plate = "AB123CD", holder = "Mario Rossi", vehicle = "BYD Dolphin Surf", premium = "412,50",
            endDate = java.time.LocalDate.now().plusDays(19).format(dateFormat),
        ))
        for (day in 10..14) files.saveDocument("2026-01-$day Documentazione polizza_$day.pdf", samplePdf())
        val now = System.currentTimeMillis()
        store.saveResult(Policy.DEFAULT_ID, PolicyResult(1, listOf(
            Communication("a", Policy.DEFAULT_ID, "La tua documentazione polizza auto", now,
                "Gentile cliente,\nLa tua polizza scade il 15/01/2027. Il premio di rinnovo è 412,50 €.", listOf("a.pdf")),
            Communication("b", Policy.DEFAULT_ID, "Avviso di pagamento", now - 86_400_000, "Paga entro il 10/01/2027.", emptyList()),
        ), emptyList(), setOf("a", "b")))
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withText("Scade tra 19 giorni")).perform(scrollTo())
            onView(withText("1234567890")).perform(scrollTo())
            screenshot("7-iniziale")
            onView(withText("Mostra tutti (5)")).perform(scrollTo())
            screenshot("8-documenti")
            onView(withText("Avviso di pagamento")).perform(scrollTo())
            screenshot("9-comunicazioni")
        }
    }

    @Test
    fun conservaIlSinistro() {
        store.savePolicy(Policy.DEFAULT.copy(number = "1234567890", plate = "AB123CD", holder = "Rossi Mario"))
        files.saveDocument("2026-01-10 polizza.pdf", samplePdf())
        val intent = Intent(context, ClaimActivity::class.java).putExtra(PolicyActivity.EXTRA_ID, Policy.DEFAULT_ID)
        ActivityScenario.launch<ClaimActivity>(intent).use {
            screenshot("4-sinistro")
            onView(withText("polizza.pdf")).perform(scrollTo())
            screenshot("4b-dati")
            onView(withText("Usa data e ora di adesso")).perform(scrollTo(), click())
            field("Luogo *", "Via Roma 1, Monza")
            onView(withText(containsString("Mancano:"))).perform(scrollTo())
            screenshot("5-denuncia")
        }
        val claim = store.claim(Policy.DEFAULT_ID)
        assertEquals("Via Roma 1, Monza", claim[ClaimField.PLACE])
        assertTrue(claim[ClaimField.DATE].isNotEmpty())
    }

    @Test
    fun rileggeIDocumentiEGestisceIPdfNonValidi() {
        val pdf = samplePdf()
        files.saveDocument("a/b: prova.pdf", pdf)
        files.saveDocument("a/b: prova.pdf", pdf)
        val saved = files.documents().single()
        val shared = context.contentResolver.openInputStream(files.uri(saved))!!.use { it.readBytes() }
        assertArrayEquals(pdf, shared)
        assertNull(files.pdfText("non è un pdf".toByteArray()))
    }

    @Test
    fun mandaLAvvisoEApreLaComunicazione() {
        val message = Communication("m1", Policy.DEFAULT_ID, "Rinnovo", 1L, "La polizza scade il 15/01/2027.", listOf("a.pdf"))
        val result = PolicyResult(1, listOf(message), emptyList(), setOf("m1"))
        store.saveResult(Policy.DEFAULT_ID, result)
        Alerts.send(context, Policy.DEFAULT, result)
        Thread.sleep(1000)
        val manager = context.getSystemService(NotificationManager::class.java)
        assertTrue(manager.activeNotifications.any { it.tag == "m1" })
        manager.cancelAll()

        val intent = Intent(context, MessageActivity::class.java).putExtra(MessageActivity.EXTRA_ID, "m1")
        ActivityScenario.launch<MessageActivity>(intent).use {
            onView(withText("In evidenza")).perform(scrollTo())
            screenshot("6-comunicazione")
        }
        assertTrue("m1" in store.seenMessages(Policy.DEFAULT_ID))
        store.deletePolicy(Policy.DEFAULT_ID)
        assertTrue(store.communications.isEmpty() && store.policies.isEmpty())
    }

    private fun field(name: String, value: String) {
        onView(withContentDescription(name)).perform(scrollTo(), replaceText(value), closeSoftKeyboard())
    }

    private fun samplePdf(): ByteArray {
        PDFBoxResourceLoader.init(context)
        val lines = listOf(
            "Polizza n. 1234567890", "Contraente: ROSSI MARIO", "Codice Fiscale RSSMRA80A01F205X", "Targa: AB123CD",
            "Decorrenza: 16/01/2026", "Scadenza: 15/01/2027",
        )
        return PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            PDPageContentStream(document, page).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 12f)
                stream.newLineAtOffset(50f, 700f)
                for (line in lines) {
                    stream.showText(line)
                    stream.newLineAtOffset(0f, -20f)
                }
                stream.endText()
            }
            ByteArrayOutputStream().also { document.save(it) }.toByteArray()
        }
    }

    private fun screenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        Thread.sleep(500)
        save(name, instrumentation.uiAutomation.takeScreenshot() ?: return)
    }

    private fun save(name: String, image: Bitmap) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        File(folder).mkdirs()
        File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
