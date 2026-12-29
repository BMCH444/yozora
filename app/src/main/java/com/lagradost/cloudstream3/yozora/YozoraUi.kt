package com.lagradost.cloudstream3.yozora

import androidx.core.text.BidiFormatter
import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.UIHelper.getStatusBarHeight
import com.lagradost.cloudstream3.utils.UIHelper.popCurrentPage
import com.lagradost.cloudstream3.utils.UiText

val ScreenPadding = 20.dp
val CardShape = RoundedCornerShape(14.dp)
val PanelShape = RoundedCornerShape(20.dp)

/** A lighter shade of the main colour, readable as small text on the night background. */
val accentText: Color
    @Composable get() = MaterialTheme.colorScheme.primary.let {
        if (isLightTheme) it else Color(
            red = it.red + (1f - it.red) * 0.35f,
            green = it.green + (1f - it.green) * 0.35f,
            blue = it.blue + (1f - it.blue) * 0.35f,
        )
    }

val isLightTheme: Boolean
    @Composable get() = MaterialTheme.colorScheme.background.let { it.red + it.green + it.blue > 1.5f }

val panelColor: Color @Composable get() = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.07f)
val mutedColor: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

/**
 * Follows a LiveData. The view models keep changing the same list and post it again, so the
 * [read] block has to copy what the screen needs, and every post counts as new.
 */
@Composable
fun <T, R> LiveData<T>.watch(initial: R, read: (T?) -> R): State<R> {
    val owner = LocalLifecycleOwner.current
    // What is known already shows at once, so coming back to a screen does not begin with an empty one
    val state = remember(this) {
        val known = try {
            value?.let(read) ?: initial
        } catch (_: ConcurrentModificationException) {
            initial
        }
        mutableStateOf(known, neverEqualPolicy())
    }
    DisposableEffect(this, owner) {
        val observer = Observer<T> { value ->
            // The list may be changing on another thread, in that case one more post follows
            state.value = try {
                read(value)
            } catch (_: ConcurrentModificationException) {
                return@Observer
            }
        }
        observe(owner, observer)
        onDispose { removeObserver(observer) }
    }
    return state
}

@Composable
fun <T> LiveData<T>.watch(): State<T?> = watch(null) { it }

@Composable
fun UiText?.text(): String? = this?.asStringNull(LocalContext.current)?.takeIf { it.isNotBlank() }

/** Old Android versions do not report the bars to Compose here, so the height is read directly. */
@Composable
fun Modifier.topInset(): Modifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) statusBarsPadding()
    else padding(top = with(LocalDensity.current) { LocalContext.current.getStatusBarHeight().toDp() })

@Composable
fun Modifier.bottomInset(): Modifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) navigationBarsPadding() else this

fun posterRequest(context: Context, url: String?, headers: Map<String, String>?): ImageRequest =
    ImageRequest.Builder(context)
        .data(url)
        .crossfade(true)
        .apply {
            if (!headers.isNullOrEmpty()) {
                httpHeaders(NetworkHeaders.Builder().apply {
                    headers.forEach { (key, value) -> set(key, value) }
                }.build())
            }
        }
        .build()

/** A picture that shows the title's name while it is loading or when it is missing. */
@Composable
fun Poster(
    url: String?,
    headers: Map<String, String>?,
    name: String,
    modifier: Modifier = Modifier,
    showName: Boolean = true,
    content: @Composable BoxScope.() -> Unit = {},
) {
    Box(modifier.clip(CardShape).background(panelColor)) {
        if (showName) {
            Text(
                name,
                Modifier.align(Alignment.Center).padding(8.dp),
                color = mutedColor,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = posterRequest(LocalContext.current, url, headers),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        }
        content()
    }
}

@Composable
fun BoxScope.WatchedBar(progress: Float) {
    if (progress <= 0f) return
    Box(
        Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp)
            .background(Color.White.copy(alpha = 0.3f))
    ) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f))
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}

@Composable
fun YzIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = MaterialTheme.colorScheme.onBackground) =
    Icon(painterResource(icon), null, modifier.size(size), tint = tint)

/** The one main button of a screen. */
@Composable
fun MainButton(
    text: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = R.drawable.yz_play,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.5f)
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) YzIcon(icon, size = 22.dp, tint = Color.White)
        Text(
            text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun RoundButton(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    background: Color = Color.Black.copy(alpha = 0.45f),
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Box(
        modifier.size(46.dp).clip(CircleShape).background(background)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) { YzIcon(icon, tint = tint) }
}

/** An icon with its name under it. */
@Composable
fun ActionButton(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val color = if (active) accentText else MaterialTheme.colorScheme.onBackground
    Column(
        modifier.clip(CardShape).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        YzIcon(icon, tint = color)
        Text(label, color = color, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Choice(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary else panelColor)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(
            text, fontSize = 14.sp, maxLines = 1,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(horizontal = ScreenPadding, vertical = 14.dp),
    fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground
)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, onMore: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth()
            .then(if (onMore != null) Modifier.clickable(onClick = onMore) else Modifier)
            .padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (onMore != null) YzIcon(R.drawable.yz_chevron, size = 20.dp, tint = mutedColor)
    }
}

/** Something went wrong or there is nothing yet: say so, and give one way out. */
@Composable
fun Notice(
    @DrawableRes icon: Int,
    title: String,
    text: String?,
    modifier: Modifier = Modifier,
    button: String? = null,
    onClick: () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(84.dp).clip(CircleShape).background(panelColor),
            contentAlignment = Alignment.Center
        ) { YzIcon(icon, size = 36.dp, tint = accentText) }
        Spacer(Modifier.height(18.dp))
        Text(
            title, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (text != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text, fontSize = 14.sp, textAlign = TextAlign.Center, color = mutedColor,
                maxLines = 6, overflow = TextOverflow.Ellipsis
            )
        }
        if (button != null) {
            Spacer(Modifier.height(20.dp))
            MainButton(button, icon = null, onClick = onClick)
        }
    }
}

/** A placeholder with the shape of what is loading. */
@Composable
fun Skeleton(modifier: Modifier) {
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(
        0.05f, 0.12f, infiniteRepeatable(tween(850, easing = LinearEasing), RepeatMode.Reverse), label = "pulse"
    )
    Box(modifier.clip(CardShape).background(MaterialTheme.colorScheme.onBackground.copy(alpha = pulse)))
}

fun fadeInto(color: Color) = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.35f), 0.25f to Color.Transparent, 0.45f to Color.Transparent, 1f to color
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(
    title: String?,
    onClose: () -> Unit,
    /** Stays in sight while the rest is scrolled. */
    bottom: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            if (title != null) {
                Text(
                    title, Modifier.padding(horizontal = 24.dp).padding(bottom = 10.dp),
                    fontSize = 19.sp, fontWeight = FontWeight.Bold
                )
            }
            content()
        }
        bottom()
    }
}

/** Asks before something is lost. */
@Composable
fun ConfirmSheet(title: String, text: String?, button: String, onClose: () -> Unit, onYes: () -> Unit) = Sheet(title, onClose) {
    if (text != null) Text(text, Modifier.padding(horizontal = 24.dp), fontSize = 15.sp, lineHeight = 22.sp, color = mutedColor)
    MainButton(button, Modifier.fillMaxWidth().padding(24.dp, 18.dp, 24.dp, 6.dp), icon = R.drawable.yz_trash) {
        onClose()
        onYes()
    }
}

@Composable
fun SheetRow(
    text: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    detail: String? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            YzIcon(icon, tint = accentText)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) accentText else MaterialTheme.colorScheme.onBackground
            )
            if (!detail.isNullOrBlank()) {
                Text(detail, fontSize = 13.sp, color = mutedColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (selected) YzIcon(R.drawable.yz_check, size = 22.dp, tint = accentText)
    }
}

val listPadding = PaddingValues(bottom = 28.dp)

@Composable
fun Page(content: @Composable BoxScope.() -> Unit) =
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), content = content)

fun Modifier.posterShape() = fillMaxWidth().aspectRatio(2f / 3f)

fun Activity?.goBack() {
    (this as? FragmentActivity)?.popCurrentPage()
}

/**
 * Where a long text begins. A text in the other direction than the screen would otherwise start at the wrong side,
 * and lose the beginning of its last line when it is cut.
 */
fun readingSide(text: String): TextAlign =
    if (BidiFormatter.getInstance().isRtl(text)) TextAlign.Right else TextAlign.Left
