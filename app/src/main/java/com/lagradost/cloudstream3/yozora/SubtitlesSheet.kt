package com.lagradost.cloudstream3.yozora

import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.syncproviders.AccountManager
import com.lagradost.cloudstream3.syncproviders.AuthLoginResponse
import com.lagradost.cloudstream3.syncproviders.SubtitleRepo
import com.lagradost.cloudstream3.ui.subtitles.SUBTITLE_AUTO_SELECT_KEY
import com.lagradost.cloudstream3.ui.subtitles.SubtitlesFragment
import com.lagradost.cloudstream3.ui.subtitles.SubtitlesFragment.Companion.getAutoSelectLanguageTagIETF
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val names = listOf("ar" to "العربية", "fr" to "Français", "en" to "English", "es" to "Español", "tr" to "Türkçe", "de" to "Deutsch")

/** Which subtitles to use, where they come from and how they look. */
@Composable
fun SubtitlesSheet(onClose: () -> Unit) {
    val activity = LocalActivity.current
    var language by remember { mutableStateOf(getAutoSelectLanguageTagIETF()) }
    var asking by remember { mutableStateOf<String?>(null) }

    Sheet(stringResource(R.string.yz_subtitles), onClose) {
        SwitchRow(YozoraPrefs.findSubtitles, R.string.yz_find_subs, R.string.yz_find_subs_text)
        Header(R.string.yz_subs_language)
        names.chunked(3).forEach { row ->
            Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (code, name) ->
                    Choice(name, language == code) {
                        setKey(SUBTITLE_AUTO_SELECT_KEY, code)
                        language = code
                    }
                }
            }
        }
        Header(R.string.yz_subs_places)
        SheetRow("OpenSubtitles", icon = R.drawable.yz_check, detail = stringResource(R.string.yz_works_alone)) {}
        listOf(
            Triple(AccountManager.subDlApi.idPrefix, "SubDL", "https://subdl.com/panel/api"),
            Triple(AccountManager.subSourceApi.idPrefix, "SubSource", "https://subsource.net/dashboard/profile"),
        ).forEach { (id, name, page) ->
            KeyRow(AccountManager.subtitleProviders.first { it.idPrefix == id }, name, page, asking == id) { asking = if (asking == id) null else id }
        }
        Header(R.string.yz_look)
        SheetRow(stringResource(R.string.yz_subs_style), icon = R.drawable.yz_palette) {
            onClose()
            SubtitlesFragment.push(activity, false)
        }
    }
}

@Composable
private fun Header(text: Int) = Text(
    stringResource(text), Modifier.padding(horizontal = 24.dp).padding(top = 14.dp, bottom = 6.dp),
    fontSize = 14.sp, fontWeight = FontWeight.Bold, color = mutedColor
)

/** A service that wants a free key of the user. */
@Composable
private fun KeyRow(repo: SubtitleRepo, name: String, page: String, open: Boolean, onToggle: () -> Unit) {
    val scope = rememberCoroutineScope()
    val browser = LocalUriHandler.current
    var changes by remember { mutableIntStateOf(0) }
    val user = remember(changes) { repo.authUser() }
    var key by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }

    SheetRow(
        name, icon = if (user != null) R.drawable.yz_check else R.drawable.yz_plus,
        detail = stringResource(if (user != null) R.string.yz_key_on else R.string.yz_key_add), onClick = onToggle
    )
    if (!open) return
    if (user != null) {
        SheetRow(stringResource(R.string.yz_key_remove), icon = R.drawable.yz_trash) {
            scope.launch {
                withContext(Dispatchers.IO) { repo.logout(user) }
                changes++
                onToggle()
            }
        }
        return
    }
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicTextField(
            key, { key = it.trim() }, Modifier.fillMaxWidth().height(50.dp).clip(CardShape).background(panelColor), singleLine = true,
            textStyle = TextStyle(MaterialTheme.colorScheme.onBackground, 15.sp), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { field ->
                Box(Modifier.fillMaxSize().padding(horizontal = 14.dp), Alignment.CenterStart) {
                    if (key.isEmpty()) Text(stringResource(R.string.yz_key_paste), color = mutedColor, fontSize = 15.sp)
                    field()
                }
            }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MainButton(
                stringResource(if (checking) R.string.yz_key_checking else R.string.yz_save), Modifier.weight(1f), icon = null,
                enabled = key.length > 5 && !checking
            ) {
                checking = true
                scope.launch {
                    val works = withContext(Dispatchers.IO) {
                        try {
                            repo.login(AuthLoginResponse(password = key, username = null, email = null, server = null))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            logError(t)
                            false
                        }
                    }
                    checking = false
                    if (works) {
                        key = ""
                        changes++
                        onToggle()
                    } else showToast(R.string.yz_key_wrong, Toast.LENGTH_LONG)
                }
            }
            Choice(stringResource(R.string.yz_key_get), false, Modifier.align(Alignment.CenterVertically)) {
                try {
                    browser.openUri(page)
                } catch (t: Throwable) {
                    logError(t)
                }
            }
        }
    }
}
