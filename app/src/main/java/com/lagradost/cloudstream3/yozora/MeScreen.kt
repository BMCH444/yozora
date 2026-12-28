package com.lagradost.cloudstream3.yozora

import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import coil3.compose.AsyncImage
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.settings.SettingsAccountScreen
import com.lagradost.cloudstream3.ui.subtitles.SubtitlesFragment
import com.lagradost.cloudstream3.utils.BackupUtils
import com.lagradost.cloudstream3.utils.BackupUtils.restorePrompt
import com.lagradost.cloudstream3.utils.BiometricAuthenticator.authCallback
import com.lagradost.cloudstream3.utils.BiometricAuthenticator.biometricPrompt
import com.lagradost.cloudstream3.utils.BiometricAuthenticator.deviceHasPasswordPinLock
import com.lagradost.cloudstream3.utils.BiometricAuthenticator.promptInfo
import com.lagradost.cloudstream3.utils.BiometricAuthenticator.startBiometricAuthentication
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.UIHelper.navigate
import com.lagradost.cloudstream4.rememberAppSettings
import com.lagradost.cloudstream4.theme.perfToColor
import com.mihon.common.preference.PreferenceData
import com.mihon.presentation.settings.collectAsState

private enum class MeSheet { Player, Look, Privacy, Stats }

@Composable
fun MeScreen() {
    val activity = LocalActivity.current
    val context = LocalContext.current
    var sheet by remember { mutableStateOf<MeSheet?>(null) }

    val number by DataStoreHelper.selectedAccountNumberFlow.collectAsState()
    val account = remember(number) { DataStoreHelper.getCurrentAccount() ?: DataStoreHelper.getDefaultAccount(context) }

    Page {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).topInset().padding(bottom = 28.dp)) {
            ScreenTitle(stringResource(R.string.yz_tab_me))

            Row(
                Modifier.padding(horizontal = ScreenPadding).fillMaxWidth().clip(PanelShape).background(panelColor)
                    .clickable {
                        activity.navigate(
                            R.id.accountSelectActivity, Bundle().apply { putBoolean("isFromMainActivity", true) }
                        )
                    }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    account.customImage ?: DataStoreHelper.profileImages.getOrNull(account.defaultImageIndex)
                    ?: DataStoreHelper.profileImages.first(),
                    null, Modifier.size(56.dp).clip(CircleShape), contentScale = ContentScale.Crop
                )
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(
                        account.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(stringResource(R.string.yz_switch_profile), fontSize = 13.sp, color = mutedColor)
                }
                YzIcon(R.drawable.yz_chevron, size = 20.dp, tint = mutedColor)
            }

            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.padding(horizontal = ScreenPadding).fillMaxWidth().clip(PanelShape).background(panelColor)
            ) { SwitchRow(YozoraPrefs.incognito, R.string.yz_incognito, R.string.yz_incognito_text) }
            Spacer(Modifier.height(10.dp))
            MeRow(R.drawable.yz_clock, R.string.yz_stats, R.string.yz_stats_text) { sheet = MeSheet.Stats }
            MeRow(R.drawable.yz_download, R.string.title_downloads) { activity.navigate(R.id.navigation_downloads) }
            MeRow(R.drawable.yz_extension, R.string.yz_sources_title, R.string.yz_sources_text) {
                activity.navigate(R.id.navigation_settings_extensions)
            }
            MeRow(R.drawable.yz_play, R.string.yz_player, R.string.yz_player_text) { sheet = MeSheet.Player }
            MeRow(R.drawable.yz_subs, R.string.yz_subtitles, R.string.yz_subtitles_text) {
                SubtitlesFragment.push(activity, false)
            }
            MeRow(R.drawable.yz_palette, R.string.yz_look, R.string.yz_look_text) { sheet = MeSheet.Look }
            MeRow(R.drawable.yz_cloud, R.string.yz_accounts, R.string.yz_accounts_text) {
                activity.navigate(R.id.navigation_settings_account)
            }
            MeRow(R.drawable.yz_lock, R.string.yz_privacy, R.string.yz_privacy_text) { sheet = MeSheet.Privacy }
            MeRow(R.drawable.yz_tune, R.string.yz_advanced, R.string.yz_advanced_text) {
                activity.navigate(R.id.navigation_yozora_advanced)
            }

            Text(
                stringResource(R.string.app_name) + " " + BuildConfig.VERSION_NAME,
                Modifier.align(Alignment.CenterHorizontally).padding(top = 22.dp), fontSize = 13.sp, color = mutedColor
            )
        }
    }

    val settings = rememberAppSettings()
    when (sheet) {
        MeSheet.Player -> Sheet(stringResource(R.string.yz_player), { sheet = null }) {
            val player = settings.player
            SwitchRow(player.autoPlayEnabled, R.string.yz_autoplay)
            SwitchRow(player.skipOpEnabled, R.string.yz_skip_intro, R.string.yz_skip_intro_text)
            SwitchRow(player.doubleTapToSeekEnabled, R.string.yz_double_tap, R.string.yz_double_tap_text)
            SwitchRow(player.tiktokEnabled, R.string.yz_hold_speed)
            SwitchRow(player.swipeVerticalEnabled, R.string.yz_swipe_vertical)
            SwitchRow(player.swipeHorizontalEnabled, R.string.yz_swipe_horizontal)
            SwitchRow(player.pipEnabled, R.string.yz_pip, R.string.yz_pip_text)
            SwitchRow(YozoraPrefs.startFullscreen, R.string.yz_start_fullscreen, R.string.yz_start_fullscreen_text)
            SwitchRow(YozoraPrefs.switchSlowLinks, R.string.yz_switch_links, R.string.yz_switch_links_text)
        }

        MeSheet.Stats -> StatsSheet { sheet = null }

        MeSheet.Look -> LookSheet(settings.ui.theme, settings.ui.primaryColor) { sheet = null }

        MeSheet.Privacy -> Sheet(stringResource(R.string.yz_privacy), { sheet = null }) {
            SheetRow(
                stringResource(R.string.yz_backup), icon = R.drawable.yz_cloud, detail = stringResource(R.string.yz_backup_text)
            ) {
                sheet = null
                activity?.let { BackupUtils.backup(it) }
            }
            SheetRow(stringResource(R.string.yz_restore), icon = R.drawable.yz_replay) {
                sheet = null
                (activity as? FragmentActivity)?.restorePrompt()
            }
            SwitchRow(settings.security.biometrics, R.string.yz_app_lock, R.string.yz_app_lock_text) { on ->
                val owner = activity as? FragmentActivity ?: return@SwitchRow false
                if (!on) return@SwitchRow true
                if (!deviceHasPasswordPinLock(owner)) {
                    showToast(R.string.yz_no_screen_lock, Toast.LENGTH_LONG)
                    return@SwitchRow false
                }
                // Prove it works before it can lock anyone out
                startBiometricAuthentication(owner, R.string.biometric_authentication_title, false)
                promptInfo?.let {
                    authCallback = SettingsAccountScreen
                    biometricPrompt?.authenticate(it)
                }
                true
            }
        }

        null -> Unit
    }
}

@Composable
private fun MeRow(@DrawableRes icon: Int, title: Int, detail: Int? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = ScreenPadding, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(44.dp).clip(CardShape).background(panelColor), Alignment.Center) {
            YzIcon(icon, size = 22.dp, tint = accentText)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                stringResource(title), fontSize = 16.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (detail != null) Text(stringResource(detail), fontSize = 13.sp, color = mutedColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        YzIcon(R.drawable.yz_chevron, size = 20.dp, tint = mutedColor)
    }
}

/** [allow] can refuse the change. */
@Composable
private fun SwitchRow(preference: PreferenceData<Boolean>, title: Int, detail: Int? = null, allow: (Boolean) -> Boolean = { true }) {
    val on by preference.collectAsState()
    SwitchRow(on, title, detail) { if (allow(it)) preference.set(it) }
}

@Composable
fun SwitchRow(choice: YozoraSwitch, title: Int, detail: Int? = null) {
    val on by choice.flow.collectAsState()
    SwitchRow(on, title, detail) { choice.isOn = it }
}

@Composable
private fun SwitchRow(on: Boolean, title: Int, detail: Int?, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 24.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(stringResource(title), fontSize = 16.sp, color = MaterialTheme.colorScheme.onBackground)
            if (detail != null) Text(stringResource(detail), fontSize = 13.sp, color = mutedColor)
        }
        Switch(on, null)
    }
}

/** The colours that are easy to read on both the dark and the light look. */
private val niceColors = listOf("Yozora", "Lavender", "CarnationPink", "Party", "Orange", "Green", "CoolBlue", "Purple")

/** Four looks and the colours. The rest of the themes stay in the advanced settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LookSheet(theme: PreferenceData<String>, color: PreferenceData<String>, onClose: () -> Unit) {
    val activity = LocalActivity.current
    val currentTheme by theme.collectAsState()
    val currentColor by color.collectAsState()

    fun <T> change(preference: PreferenceData<T>, value: T) {
        preference.set(value)
        onClose()
        activity?.recreate()
    }

    Sheet(stringResource(R.string.yz_look), onClose) {
        val themes = listOfNotNull(
            "Yozora" to R.string.yz_theme_night, "Amoled" to R.string.yz_theme_black, "Light" to R.string.yz_theme_light,
            ("System" to R.string.yz_theme_system).takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q }
        )
        themes.forEach { (key, name) ->
            SheetRow(stringResource(name), selected = key == currentTheme) { change(theme, key) }
        }
        Text(
            stringResource(R.string.yz_color), Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            fontSize = 16.sp, fontWeight = FontWeight.Bold
        )
        FlowRow(
            Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // One that was picked before in the advanced settings stays visible
            (niceColors + currentColor).distinct().forEach { key ->
                Box(
                    Modifier.size(48.dp)
                        .border(3.dp, if (key == currentColor) MaterialTheme.colorScheme.onBackground else Color.Transparent, CircleShape)
                        .padding(6.dp).clip(CircleShape).background(perfToColor(key).color)
                        .clickable(onClickLabel = key) { change(color, key) }
                )
            }
        }
    }
}
