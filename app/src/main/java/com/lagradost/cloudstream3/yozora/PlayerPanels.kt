package com.lagradost.cloudstream3.yozora

import android.app.Activity
import android.app.Dialog
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.UIHelper
import com.lagradost.cloudstream4.compose.CloudStreamThemeAppSettings
import kotlinx.coroutines.delay

private val Night = Color(0xF20B0F24)
private val OnNight = Color(0xFFEEF0FF)
private val MutedOnNight = Color(0xFF9AA3CC)

/** Over a video everything is dark, whatever the theme of the app is. */
@Composable
fun PlayerTheme(content: @Composable () -> Unit) = CloudStreamThemeAppSettings {
    MaterialTheme(
        MaterialTheme.colorScheme.copy(
            background = Color(0xFF0B0F24), surface = Color(0xFF0B0F24),
            onBackground = OnNight, onSurface = OnNight, onSurfaceVariant = MutedOnNight,
        )
    ) { CompositionLocalProvider(LocalContentColor provides OnNight, content = content) }
}

/**
 * Opens a panel at the end side, or at the bottom when the phone is held upright. The video
 * stays visible and keeps playing next to it.
 */
fun Activity.showPlayerPanel(
    title: String,
    startAt: Int = 0,
    onClosed: () -> Unit,
    content: LazyListScope.(close: () -> Unit) -> Unit,
): Dialog {
    val dialog = ComponentDialog(this, R.style.DialogFullscreenPlayer)
    val close = { if (dialog.isShowing && !isFinishing) dialog.dismiss() }
    dialog.setContentView(ComposeView(this).apply {
        setContent { PlayerTheme { Panel(title, startAt, close) { content(close) } } }
    })
    dialog.setOnDismissListener { onClosed() }
    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        setWindowAnimations(0)
        WindowCompat.setDecorFitsSystemWindows(this, false)
        WindowCompat.getInsetsController(this, decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (!UIHelper.keepSystemBars) hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    dialog.show()
    return dialog
}

@Composable
private fun Panel(title: String, startAt: Int, close: () -> Unit, content: LazyListScope.() -> Unit) {
    val upright = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    val side = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }

    Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, onClick = close)) {
        AnimatedVisibility(
            shown, Modifier.align(if (upright) Alignment.BottomCenter else Alignment.CenterEnd),
            enter = if (upright) slideInVertically(tween(220)) { it } else slideInHorizontally(tween(220)) { it * side }
        ) {
            val shape = if (upright) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            else RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
            val size = if (upright) Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.62f).dp)
            else Modifier.width(340.dp).fillMaxHeight()
            Column(
                size.clip(shape).background(if (UIHelper.keepSystemBars) Color(0xFF161D3F) else Night).clickable(interactionSource = null, indication = null) {}
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 10.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(title, Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    RoundButton(
                        R.drawable.yz_close, stringResource(R.string.yz_close), background = Color.Transparent,
                        tint = MutedOnNight, onClick = close
                    )
                }
                LazyColumn(
                    state = rememberLazyListState(startAt), contentPadding = PaddingValues(bottom = 20.dp), content = content
                )
            }
        }
    }
}

/** A short message over the video, with what can be done about it. */
class PlayerNotice(val text: String, val actions: List<Pair<String, () -> Unit>> = emptyList())

@Composable
fun PlayerNoticeBar(notice: PlayerNotice?, onGone: (PlayerNotice) -> Unit) = PlayerTheme {
    if (notice != null) {
        LaunchedEffect(notice) {
            delay(if (notice.actions.isEmpty()) 4000 else 8000)
            onGone(notice)
        }
        Row(
            Modifier.clip(RoundedCornerShape(16.dp)).background(Night).padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(notice.text, Modifier.weight(1f, false).padding(end = 10.dp, top = 13.dp, bottom = 13.dp), fontSize = 14.sp, maxLines = 2)
            notice.actions.forEach { (name, action) ->
                Text(
                    name, Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                        onGone(notice)
                        action()
                    }.padding(horizontal = 10.dp, vertical = 13.dp),
                    fontSize = 14.sp, fontWeight = FontWeight.Bold, color = accentText, maxLines = 1
                )
            }
        }
    }
}

fun LazyListScope.row(
    text: String, icon: Int? = null, detail: String? = null, selected: Boolean = false, onClick: () -> Unit
) = item { SheetRow(text, icon = icon, detail = detail, selected = selected, onClick = onClick) }

/** A title with a few values under it. */
@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.choices(title: Int, names: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) = item {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(title), fontSize = 14.sp, color = MutedOnNight)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            names.forEachIndexed { index, (name, selected) -> Choice(name, selected) { onPick(index) } }
        }
    }
}
