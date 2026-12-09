package tv.sloopy.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.sloopy.TLog
import tv.sloopy.core.model.Account
import tv.sloopy.data.ProviderKind
import tv.sloopy.data.ProviderRecord
import tv.sloopy.data.ProviderStore
import tv.sloopy.ui.SloopyViewModel
import tv.sloopy.ui.common.Hairline
import tv.sloopy.ui.common.Label
import tv.sloopy.ui.common.LiveDot
import tv.sloopy.ui.common.QrCode
import tv.sloopy.ui.common.SloopyButton
import tv.sloopy.ui.theme.Sloopy
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@UnstableApi
@Composable
fun ProviderScreen(vm: SloopyViewModel, providerId: String?, onDone: () -> Unit, onBack: () -> Unit) {
    val existing = remember(providerId) { providerId?.let { vm.providers.get(it) } }
    var kind by remember { mutableStateOf(existing?.kind ?: ProviderKind.XTREAM) }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var url by remember { mutableStateOf(existing?.baseUrl ?: "") }
    var user by remember { mutableStateOf(existing?.username ?: "") }
    var pass by remember { mutableStateOf(existing?.password ?: "") }
    var epgUrl by remember { mutableStateOf(existing?.epgUrl ?: "") }
    var transfer by remember { mutableStateOf(false) }
    var transferCode by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Account?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val firstField = remember { FocusRequester() }
    val providerList by vm.providerList.collectAsState()
    val codeServer by vm.codeServer.collectAsState()
    val codeFocus = remember { FocusRequester() }
    val toCode = Modifier.focusProperties { right = if (codeServer.isNotBlank() && existing == null) codeFocus else FocusRequester.Default }
    val hasProviders = providerList.isNotEmpty()

    // Nothing set up yet: a window over the form, cursor on the code field, so a friend with a
    // code is in within seconds. The other ways in sit under it.
    var welcome by remember { mutableStateOf(!hasProviders && existing == null) }
    val welcomeCode = remember { FocusRequester() }
    var welcomeEntry by remember { mutableStateOf("") }
    BackHandler { onBack() }

    fun build(): ProviderRecord? {
        val id = existing?.id ?: ProviderStore.newId()
        return try {
            when (kind) {
                ProviderKind.XTREAM -> {
                    val creds = tv.sloopy.core.xtream.XtreamCredentials.parse(url, user, pass)
                    ProviderRecord(id, ProviderKind.XTREAM, name.ifBlank { creds.baseUrl.substringAfter("://") }, creds.baseUrl, creds.username, creds.password, null, existing?.container ?: tv.sloopy.core.model.StreamContainer.TS)
                }
                ProviderKind.M3U -> {
                    val u = url.trim()
                    if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) throw IllegalArgumentException("Playlist address must start with http:// or https://")
                    ProviderRecord(id, ProviderKind.M3U, name.ifBlank { "Playlist" }, u, "", "", epgUrl.trim().ifBlank { null })
                }
                ProviderKind.DEMO -> existing
            }
        } catch (e: Exception) { error = TLog.userMessage(e); null }
    }

    /** A login arrived from the phone page or a code: fill the form, test, and save without another press. */
    fun applyPayload(p: tv.sloopy.pair.PairPayload) {
        error = null; result = null
        val looksM3u = p.user.isEmpty() && !p.url.contains("get.php") && !p.url.contains("player_api")
        kind = if (looksM3u) ProviderKind.M3U else ProviderKind.XTREAM
        name = p.name
        // A pasted get.php link carries the login in its query: split it out so the
        // password never sits in the Server field on screen.
        val split = if (!looksM3u) runCatching { tv.sloopy.core.xtream.XtreamCredentials.parse(p.url, p.user, p.pass) }.getOrNull() else null
        url = split?.baseUrl ?: p.url; user = split?.username ?: p.user; pass = split?.password ?: p.pass
        val rec = build() ?: return
        testing = true
        scope.launch {
            if (rec.kind == ProviderKind.XTREAM) {
                runCatching { vm.catalog.testXtream(rec) }
                    .onSuccess { result = it; vm.saveProvider(rec); vm.refresh(rec); onDone() }
                    .onFailure { error = TLog.userMessage(it) }
            } else {
                vm.saveProvider(rec); vm.refresh(rec); onDone()
            }
            testing = false
        }
    }

    fun redeem(code: String) {
        error = null; result = null; testing = true
        scope.launch {
            runCatching { tv.sloopy.pair.CodeClient.redeem(codeServer, code) }
                .onSuccess { testing = false; applyPayload(it) }
                .onFailure { testing = false; error = TLog.userMessage(it) }
        }
    }
    LaunchedEffect(welcome) { delay(80); runCatching { if (welcome) welcomeCode.requestFocus() else firstField.requestFocus() } }
    BackHandler(enabled = welcome) { welcome = false }

    Box(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxSize().background(Sloopy.ground).padding(horizontal = 72.dp, vertical = 40.dp)) {
        Column(Modifier.width(600.dp).verticalScroll(rememberScrollState())) {
            Label("Settings · Providers · " + if (existing == null) "New" else "Edit")
            Text(if (!hasProviders && existing == null) "NOTHING'S PLUGGED IN YET" else if (existing == null) "ADD A PROVIDER" else "EDIT PROVIDER", style = Sloopy.titleHuge.copy(fontSize = androidx.compose.ui.unit.TextUnit(54f, androidx.compose.ui.unit.TextUnitType.Sp)), modifier = Modifier.padding(top = 8.dp), maxLines = 1)

            Row(Modifier.padding(top = 14.dp)) {
                SloopyButton("Xtream codes", onClick = { kind = ProviderKind.XTREAM; transfer = false }, primary = kind == ProviderKind.XTREAM && !transfer, modifier = Modifier.focusRequester(firstField).then(toCode))
                Spacer(Modifier.width(10.dp))
                SloopyButton("M3U playlist", onClick = { kind = ProviderKind.M3U; transfer = false }, primary = kind == ProviderKind.M3U && !transfer, modifier = toCode)
                if (existing == null && codeServer.isNotBlank()) { Spacer(Modifier.width(10.dp)); SloopyButton("Transfer from another stick", onClick = { transfer = true }, primary = transfer, modifier = toCode) }
            }

            if (transfer) {
                Text("On the other stick: Settings › Transfer shows an eight-character code. Type it here and this stick becomes a copy: login, favourites, order, History and settings.", style = Sloopy.body.copy(color = Sloopy.muted), modifier = Modifier.padding(top = 18.dp).width(560.dp))
                Field("Transfer code", transferCode, { transferCode = it.uppercase() }, mono = true, placeholder = "XXXX-XXXX")
                Row(Modifier.padding(top = 20.dp)) {
                    SloopyButton(if (testing) "Hang on…" else "Transfer", primary = true, enabled = !testing && tv.sloopy.sync.SyncClient.normalise(transferCode).length == 8, onClick = {
                        error = null; testing = true
                        scope.launch {
                            runCatching { vm.restoreFromCode(transferCode) }
                                .onSuccess { testing = false; vm.toast("Copied from your other stick: $it"); onDone() }
                                .onFailure { testing = false; error = TLog.userMessage(it) }
                        }
                    })
                    if (hasProviders) { Spacer(Modifier.width(10.dp)); SloopyButton("Cancel", onClick = onBack) }
                }
                if (error != null) Text(error!!, style = Sloopy.bodyBig.copy(color = Sloopy.amber), modifier = Modifier.padding(top = 18.dp))
            } else {
            Field("Name", name, { name = it }, placeholder = "Home")
            if (kind == ProviderKind.XTREAM) {
                Field("Server", url, { url = it }, mono = true, placeholder = "http://host:port  or paste a get.php link", keyboard = KeyboardType.Uri)
                if (url.trim().startsWith("http://", true)) Warn("Plain HTTP. Your login travels unencrypted on this network. Use https if your provider offers it.")
                Field("Username", user, { user = it }, mono = true)
                Field("Password", pass, { pass = it }, mono = true, password = true)
            } else {
                Field("Playlist URL", url, { url = it }, mono = true, placeholder = "https://host/playlist.m3u", keyboard = KeyboardType.Uri)
                Field("Guide URL (XMLTV, optional)", epgUrl, { epgUrl = it }, mono = true, placeholder = "https://host/guide.xml", keyboard = KeyboardType.Uri)
            }

            Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.Top) {
                LockIcon()
                Spacer(Modifier.width(10.dp))
                Text("Stored only in this device's secure keychain. Never written to logs, crash reports or screenshots, and never sent anywhere except your provider.", style = Sloopy.body.copy(color = Sloopy.muted), modifier = Modifier.width(520.dp))
            }

            Row(Modifier.padding(top = 20.dp)) {
                if (kind == ProviderKind.XTREAM) {
                    SloopyButton(if (testing) "Testing…" else "Test connection", enabled = !testing, onClick = {
                        error = null; result = null
                        val rec = build() ?: return@SloopyButton
                        testing = true
                        scope.launch {
                            runCatching { vm.catalog.testXtream(rec) }
                                .onSuccess { result = it }
                                .onFailure { error = TLog.userMessage(it) }
                            testing = false
                        }
                    }, primary = true)
                    Spacer(Modifier.width(10.dp))
                }
                SloopyButton("Save", primary = kind != ProviderKind.XTREAM, onClick = {
                    error = null
                    val rec = build() ?: return@SloopyButton
                    scope.launch {
                        vm.saveProvider(rec)
                        vm.refresh(rec)
                        onDone()
                    }
                })
                if (hasProviders) { Spacer(Modifier.width(10.dp)); SloopyButton("Cancel", onClick = onBack) }
            }
            if (error != null) Text(error!!, style = Sloopy.bodyBig.copy(color = Sloopy.amber), modifier = Modifier.padding(top = 18.dp))

            Row(Modifier.padding(top = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("No provider yet?", style = Sloopy.body.copy(color = Sloopy.muted))
                Spacer(Modifier.width(12.dp))
                SloopyButton("Try the demo on public test streams", onClick = { vm.addDemo(); onDone() })
            }
            }
        }

        Spacer(Modifier.width(60.dp))

        Column(Modifier.width(560.dp)) {
            if (existing == null) {
                // Code entry first: it sits level with the buttons on the left, so a Right press
                // from them lands on it. The QR panel follows.
                if (codeServer.isNotBlank()) CodePanel(busy = testing, focusRequester = codeFocus, onRedeem = ::redeem)
                PairPanel(onReceived = ::applyPayload)
            }
            if (result != null) ResultPanel(result!!, plainHttp = url.trim().startsWith("http://", true))
        }
    }

    if (welcome) {
        Box(Modifier.fillMaxSize().background(Color(0xB3000000)), contentAlignment = Alignment.Center) {
            // The window sits over the form and the strip; the cursor must not wander out of it
            // (the buddy, 2026-12-08: Left from the code field landed on the menu behind).
            Column(Modifier.width(760.dp).background(Sloopy.ground).padding(40.dp)
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()) {
                Label("Welcome")
                Text("ADD YOUR SERVICE", style = Sloopy.titleBig)
                if (codeServer.isNotBlank()) {
                    Text("Got a six-digit code from whoever set you up? Type it and you are in.", style = Sloopy.body, modifier = Modifier.padding(top = 14.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Box(Modifier.width(260.dp)) { Field("Code", welcomeEntry, { welcomeEntry = it.filter { ch -> ch.isDigit() }.take(6) }, modifier = Modifier.focusRequester(welcomeCode), mono = true, placeholder = "000000", keyboard = KeyboardType.Number) }
                        Spacer(Modifier.width(16.dp))
                        SloopyButton(if (testing) "Hang on…" else "Use code", primary = true, enabled = !testing && welcomeEntry.length == 6, onClick = { redeem(welcomeEntry) }, modifier = Modifier.padding(bottom = 2.dp))
                    }
                    if (error != null) Text(error!!, style = Sloopy.body.copy(color = Sloopy.amber), modifier = Modifier.padding(top = 10.dp))
                    Hairline(color = Sloopy.hair2, modifier = Modifier.padding(top = 24.dp, bottom = 18.dp))
                } else Spacer(Modifier.height(18.dp))
                Label("No code? Other ways in")
                Row(Modifier.padding(top = 10.dp)) {
                    SloopyButton("Xtream codes", onClick = { kind = ProviderKind.XTREAM; transfer = false; welcome = false }, modifier = if (codeServer.isBlank()) Modifier.focusRequester(welcomeCode) else Modifier)
                    Spacer(Modifier.width(8.dp))
                    SloopyButton("M3U playlist", onClick = { kind = ProviderKind.M3U; transfer = false; welcome = false })
                    if (codeServer.isNotBlank()) { Spacer(Modifier.width(8.dp)); SloopyButton("Transfer from another stick", onClick = { transfer = true; welcome = false }) }
                }
                Row(Modifier.padding(top = 10.dp)) {
                    SloopyButton("Sign in from my phone", onClick = { welcome = false })
                    Spacer(Modifier.width(8.dp))
                    SloopyButton("Try the demo", onClick = { vm.addDemo(); onDone() })
                }
                val operatorName by vm.operatorName.collectAsState()
                Text("A STONE TOAD JOINT" + (if (operatorName.isNotBlank()) "  ·  CODES FROM ${operatorName.uppercase()}" else ""), style = Sloopy.label.copy(color = Sloopy.dim), modifier = Modifier.padding(top = 28.dp))
            }
        }
    }
    }
}

/** QR code plus address and code for signing in from a phone over the home network. */
@Composable
private fun PairPanel(onReceived: (tv.sloopy.pair.PairPayload) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var server by remember { mutableStateOf<tv.sloopy.pair.PairingServer?>(null) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val s = tv.sloopy.pair.PairingServer.start(context)
        server = s
        onDispose { runCatching { s?.stop() } }
    }
    val s = server
    val received by (s?.received ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    LaunchedEffect(received) { received?.let(onReceived) }

    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Label("Or sign in from your phone")
        if (s == null) {
            Text("Couldn't start on this network.", style = Sloopy.body.copy(color = Sloopy.muted), modifier = Modifier.padding(top = 10.dp))
            return
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.background(Color.White).padding(8.dp)) { QrCode(s.qrText, 168.dp) }
            Spacer(Modifier.width(22.dp))
            Column {
                Text("Scan this with your phone's camera, paste your provider link or login on the page, done.", style = Sloopy.body, modifier = Modifier.width(330.dp))
                Spacer(Modifier.height(14.dp))
                Label("Or open")
                Text(s.address, style = Sloopy.inputMono.copy(fontSize = androidx.compose.ui.unit.TextUnit(17f, androidx.compose.ui.unit.TextUnitType.Sp)), modifier = Modifier.padding(top = 2.dp))
                Label("and enter the code", modifier = Modifier.padding(top = 10.dp))
                Text(s.code.chunked(3).joinToString(" "), style = Sloopy.titleBig.copy(fontFamily = Sloopy.mono, fontSize = androidx.compose.ui.unit.TextUnit(34f, androidx.compose.ui.unit.TextUnitType.Sp)), modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (received != null) Text("Received. Testing the connection…", style = Sloopy.body.copy(color = Sloopy.amber), modifier = Modifier.padding(top = 12.dp))
        Hairline(color = Sloopy.hair2, modifier = Modifier.padding(top = 22.dp))
    }
}

/** Six digits from the operator, typed with the remote. */
@Composable
private fun CodePanel(busy: Boolean, focusRequester: FocusRequester, onRedeem: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
        Label("Have a login code?")
        Text("If your provider gave you a six-digit code, type it here. It works once.", style = Sloopy.body.copy(color = Sloopy.muted), modifier = Modifier.padding(top = 8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Box(Modifier.width(220.dp)) {
                Field("Code", code, { code = it.filter { ch -> ch.isDigit() }.take(6) }, modifier = Modifier.focusRequester(focusRequester), mono = true, placeholder = "000000", keyboard = KeyboardType.Number)
            }
            Spacer(Modifier.width(16.dp))
            SloopyButton(if (busy) "Hang on…" else "Use code", primary = true, enabled = !busy && code.length == 6, onClick = { onRedeem(code) }, modifier = Modifier.padding(bottom = 2.dp))
        }
        Hairline(color = Sloopy.hair2, modifier = Modifier.padding(top = 22.dp))
    }
}

@Composable
private fun LockIcon() {
    androidx.compose.foundation.Canvas(Modifier.padding(top = 3.dp).width(16.dp).height(16.dp)) {
        val w = size.width; val h = size.height; val sw = 1.5.dp.toPx()
        drawRect(Sloopy.text, topLeft = androidx.compose.ui.geometry.Offset(w * 0.15f, h * 0.45f), size = androidx.compose.ui.geometry.Size(w * 0.7f, h * 0.5f), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
        drawArc(Sloopy.text, 180f, 180f, false, topLeft = androidx.compose.ui.geometry.Offset(w * 0.28f, h * 0.05f), size = androidx.compose.ui.geometry.Size(w * 0.44f, h * 0.7f), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
    }
}

@Composable
private fun Warn(text: String) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(10.dp).height(10.dp).background(Sloopy.amber))
        Spacer(Modifier.width(10.dp))
        Text(text, style = Sloopy.body.copy(color = Sloopy.amber))
    }
}

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    password: Boolean = false,
    placeholder: String = "",
    keyboard: KeyboardType = KeyboardType.Text,
    backLeaves: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    // Two-stage focus for the remote: the row takes D-pad focus like any other item; OK opens
    // the keyboard on the inner text field; Back or Next hands focus back to the row.
    var rowFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val inner = remember { FocusRequester() }
    val row = remember { FocusRequester() }
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val style = (if (mono) Sloopy.inputMono else Sloopy.input)
    val stopEditing = {
        editing = false
        keyboardController?.hide()
        runCatching { row.requestFocus() }
    }
    LaunchedEffect(editing) {
        if (editing) { runCatching { inner.requestFocus() }; keyboardController?.show() }
    }
    // The TV keyboard is a floating window: it swallows the Back press that closes it and reports
    // no inset, so there is no reliable "keyboard closed" signal. Instead: a D-pad move off the
    // text field ends editing, and a second Back ends it explicitly (and, when backLeaves is
    // set, also lets the screen handle Back).
    var innerHadFocus by remember { mutableStateOf(false) }
    // The Back that ends editing moves focus to the row before its key-up arrives; the row must
    // swallow that key-up or the screen underneath treats it as its own Back.
    var swallowBackUp by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 14.dp).fillMaxWidth()) {
        Label(label)
        androidx.tv.material3.Surface(
            onClick = { editing = true },
            shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.compose.ui.graphics.RectangleShape),
            colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent, contentColor = Sloopy.text, focusedContentColor = Sloopy.text),
            scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1f),
            modifier = modifier.fillMaxWidth().focusRequester(row).onFocusChanged { rowFocused = it.isFocused }
                .onPreviewKeyEvent { ev ->
                    val back = ev.key == androidx.compose.ui.input.key.Key.Back || ev.key == androidx.compose.ui.input.key.Key.Escape
                    if (back && ev.type == androidx.compose.ui.input.key.KeyEventType.KeyUp && swallowBackUp) { swallowBackUp = false; true } else false
                },
        ) {
            Box(Modifier.padding(top = 6.dp).fillMaxWidth()) {
                if (!editing) {
                    val shown = if (value.isEmpty()) placeholder else if (password) "\u2022".repeat(value.length) else value
                    Text(shown, style = style.copy(color = if (value.isEmpty()) Sloopy.dim else Sloopy.text), maxLines = 1, modifier = Modifier.padding(vertical = 8.dp))
                } else {
                    BasicTextField(
                        value = value,
                        onValueChange = onChange,
                        singleLine = true,
                        textStyle = style,
                        cursorBrush = SolidColor(Sloopy.amber),
                        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { stopEditing(); onDone?.invoke() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(inner).padding(vertical = 8.dp)
                            .onFocusChanged { st ->
                                if (st.isFocused) innerHadFocus = true
                                else if (innerHadFocus) { innerHadFocus = false; editing = false; keyboardController?.hide() }
                            }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && (ev.key == androidx.compose.ui.input.key.Key.Back || ev.key == androidx.compose.ui.input.key.Key.Escape)) { stopEditing(); swallowBackUp = !backLeaves; !backLeaves } else false
                            },
                    )
                }
            }
        }
        Hairline(color = if (rowFocused || editing) Sloopy.text else Color(0xFF2E2E32), modifier = Modifier.height(if (rowFocused || editing) 2.dp else 1.dp))
    }
}

@Composable
private fun ResultPanel(a: Account, plainHttp: Boolean) {
    val df = DateTimeFormatter.ofPattern("d MMM yyyy")
    Column(Modifier.width(560.dp).background(Sloopy.ground).padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { LiveDot(); Spacer(Modifier.width(10.dp)); Label(if (a.status.equals("Active", true)) "Picture's up" else "Connection test") }
        Spacer(Modifier.height(10.dp))
        val expires = a.expiresAtEpoch?.let { e ->
            val days = (e - System.currentTimeMillis() / 1000) / 86400
            Instant.ofEpochSecond(e).atZone(ZoneId.systemDefault()).format(df).uppercase() + " · $days DAYS"
        } ?: "UNLIMITED"
        KV("Status", a.status.uppercase() + if (a.isTrial) " · TRIAL" else "", amber = true)
        KV("Expires", expires)
        KV("Connections", "${a.activeConnections} OF ${a.maxConnections} IN USE")
        KV("Formats", a.allowedFormats.joinToString(" · ").uppercase().ifBlank { "TS" })
        KV("Server time", a.serverTimeEpoch?.let { Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm")) + " · " + (a.timezone ?: "") } ?: "?")
        KV("Transport", if (plainHttp) "HTTP · NOT ENCRYPTED" else "HTTPS", amber = plainHttp)
        Spacer(Modifier.height(16.dp))
        Text("The guide and catalogue are cached on this device and refreshed at most every six hours. Your provider sees a handful of requests a day, not one per screen.", style = Sloopy.body.copy(color = Sloopy.muted))
    }
}

@Composable
private fun KV(k: String, v: String, amber: Boolean = false) {
    Column {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(k, style = Sloopy.listName.copy(color = Sloopy.muted))
            Spacer(Modifier.weight(1f))
            Text(v, style = Sloopy.mono16.copy(color = if (amber) Sloopy.amber else Sloopy.text))
        }
        Hairline(color = Sloopy.hair2)
    }
}
