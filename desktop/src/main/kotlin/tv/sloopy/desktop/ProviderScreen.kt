package tv.sloopy.desktop

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import tv.sloopy.TLog
import tv.sloopy.core.xtream.XtreamCredentials
import tv.sloopy.data.*
import tv.sloopy.pair.CodeClient
import tv.sloopy.ui.SloopyViewModel
import tv.sloopy.ui.theme.Sloopy as S

private enum class Login(val title: String) { CODE("Access code"), XTREAM("Xtream"), PLAYLIST("M3U playlist") }

@Composable
fun ProviderScreen(vm: SloopyViewModel, providerId: String?, onDone: () -> Unit, onBack: () -> Unit) {
    var advanced by remember { mutableStateOf(providerId != null) }
    if (advanced) {
        tv.sloopy.ui.settings.ProviderScreen(vm, providerId, onDone) {
            if (providerId != null) onBack() else advanced = false
        }
        return
    }
    val server by vm.codeServer.collectAsState()
    val providers by vm.providerList.collectAsState()
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(Login.XTREAM) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var url by remember(mode) { mutableStateOf("") }
    var user by remember(mode) { mutableStateOf("") }
    var password by remember(mode) { mutableStateOf("") }
    var epg by remember(mode) { mutableStateOf("") }
    var code by remember(mode) { mutableStateOf("") }
    val ready = !busy && if (mode == Login.CODE) code.length == 6 else url.isNotBlank()
    BackHandler { if (!busy && providers.isNotEmpty()) onBack() }
    fun submit() {
        if (!ready) return
        busy = true
        error = null
        scope.launch {
            try {
                val payload = if (mode == Login.CODE) CodeClient.redeem(server, code) else null
                val address = (payload?.url ?: url).trim()
                val playlist = mode == Login.PLAYLIST || (payload != null && payload.user.isEmpty() &&
                    !address.contains("get.php") && !address.contains("player_api"))
                val name = payload?.name.orEmpty()
                val id = ProviderStore.newId()
                val provider = if (playlist) {
                    val guide = epg.trim().ifBlank { null }
                    listOfNotNull(address, guide).forEach {
                        require(it.startsWith("https://", true) || it.startsWith("http://", true)) {
                            "Enter an address starting with https:// or http://"
                        }
                    }
                    ProviderRecord(id, ProviderKind.M3U, name.ifBlank { "Playlist" }, address, epgUrl = guide)
                } else {
                    val credentials = XtreamCredentials.parse(address, payload?.user ?: user, payload?.pass ?: password)
                    ProviderRecord(id, ProviderKind.XTREAM, name.ifBlank { credentials.baseUrl.substringAfter("://") },
                        credentials.baseUrl, credentials.username, credentials.password)
                }
                if (!playlist) vm.catalog.testXtream(provider)
                vm.saveProvider(provider)
                vm.stopPlayback()
                vm.refresh(provider)
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = TLog.userMessage(e)
            } finally {
                busy = false
            }
        }
    }
    DesktopPage {
        Row(Modifier.fillMaxSize().background(S.ground)) {
            Column(Modifier.fillMaxHeight().weight(.42f).background(S.surface).padding(44.dp),
                verticalArrangement = Arrangement.Center) {
                Row {
                    Text("SLOOPY", fontFamily = S.display, fontSize = 68.sp, fontWeight = FontWeight.Bold, color = S.text)
                    Text("TV", fontFamily = S.display, fontSize = 68.sp, fontWeight = FontWeight.Bold, color = S.amber)
                }
                Label("Connect your provider or explore the player with public test channels.", 16, S.textSoft,
                    modifier = Modifier.padding(vertical = 16.dp), lines = 4)
                if (!busy) {
                    Action(Icons.Outlined.PlayCircleOutline, "Try the demo", active = true, caption = true) {
                        vm.stopPlayback()
                        vm.addDemo()
                        onDone()
                    }
                    Action(Icons.Outlined.SwapHoriz, "Transfer or pair", caption = true) { advanced = true }
                }
            }
            Box(Modifier.weight(.58f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(32.dp),
                contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 452.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Label("Add a provider", 26, bold = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(Login.XTREAM, Login.PLAYLIST, Login.CODE).filter { it != Login.CODE || server.isNotBlank() }.forEach {
                            TextButton({ mode = it; error = null }, enabled = !busy) {
                                Label(it.title, color = if (mode == it) S.amber else S.textSoft, bold = mode == it)
                            }
                        }
                    }
                    if (mode == Login.CODE) {
                        Field("Six-digit code", code, !busy, true, ::submit) { code = it.filter(Char::isDigit).take(6) }
                    } else {
                        Field(if (mode == Login.PLAYLIST) "Playlist URL" else "Server URL", url, !busy, mode == Login.PLAYLIST, ::submit) { url = it }
                        if (mode == Login.XTREAM) {
                            Field("Username", user, !busy, false, ::submit) { user = it }
                            Field("Password", password, !busy, true, ::submit) { password = it }
                        } else Field("Guide URL (optional)", epg, !busy, true, ::submit) { epg = it }
                    }
                    error?.let { Label(it, 14, S.amber, lines = 4) }
                    Button(::submit, Modifier.fillMaxWidth().height(44.dp), enabled = ready) {
                        Text(if (busy) "Connecting…" else "Connect", fontWeight = FontWeight.SemiBold)
                    }
                    if (providers.isNotEmpty()) TextButton(onBack, enabled = !busy) { Text("Cancel") }
                }
            }
        }
    }
}

@Composable
private fun Field(name: String, value: String, enabled: Boolean, secret: Boolean, submit: () -> Unit, change: (String) -> Unit) {
    var reveal by remember(name) { mutableStateOf(false) }
    OutlinedTextField(value, change, Modifier.fillMaxWidth().onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.Enter) { submit(); true } else false
    }, enabled = enabled, singleLine = true, label = { Text(name) },
        visualTransformation = if (secret && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (!secret) null else { {
            IconButton({ reveal = !reveal }) {
                Icon(if (reveal) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (reveal) "Hide" else "Show")
            }
        } })
}
