package com.unshoo.vyona.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import com.codetrio.spatialflow.data.innertube.AccountManager
import com.unshoo.vyona.data.SetupPreferences
import com.unshoo.vyona.viewmodel.PlayerViewModel

// ──────────────────────────────────────────────
// Data model for each onboarding page
// ──────────────────────────────────────────────

private sealed interface SetupPage {
    data object Welcome : SetupPage
    data object Ecosystem : SetupPage
    data object SignIn : SetupPage
    data object Permissions : SetupPage
    data object Theme : SetupPage
    data object AudioQuality : SetupPage
    data object AllDone : SetupPage
}

private val PAGES = listOf(
    SetupPage.Welcome,
    SetupPage.Ecosystem,
    SetupPage.SignIn,
    SetupPage.Permissions,
    SetupPage.Theme,
    SetupPage.AudioQuality,
    SetupPage.AllDone
)

// Pages that show the "Step X of 6" counter (everything except Welcome + AllDone)
private fun stepIndexOf(page: SetupPage): Int? = when (page) {
    SetupPage.Ecosystem -> 1
    SetupPage.SignIn -> 2
    SetupPage.Permissions -> 3
    SetupPage.Theme -> 4
    SetupPage.AudioQuality -> 5
    SetupPage.AllDone -> 6
    else -> null
}

private fun hasPermission(context: android.content.Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

// ──────────────────────────────────────────────
// Root composable
// ──────────────────────────────────────────────

@Composable
fun SetupScreen(
    onSetupComplete: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val setupPrefs = remember { SetupPreferences(context) }

    var pageIndex by remember { mutableStateOf(0) }
    val currentPage = PAGES[pageIndex]

    // ── Sign-in state ──
    var showSignInWebView by remember { mutableStateOf(false) }
    var isSignedIn by remember {
        mutableStateOf(AccountManager.isLoggedIn(context.applicationContext))
    }

    // ── Theme selection state ──
    var selectedTheme by remember { mutableStateOf(setupPrefs.getThemeMode()) }

    // ── Audio quality state — internal keys match NewPipeStreamExtractor ──
    var selectedQuality by remember { mutableStateOf(setupPrefs.getAudioQuality()) }

    // ── Permission states ──
    var hasAudioPerm by remember { mutableStateOf(hasPermission(context, Manifest.permission.READ_MEDIA_AUDIO)) }
    var hasNotifPerm by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            else true
        )
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasAudioPerm = granted }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasNotifPerm = granted }

    // ── Navigation helpers ──
    fun goNext() {
        if (pageIndex < PAGES.lastIndex) pageIndex++
        else {
            setupPrefs.markSetupComplete()
            onSetupComplete()
        }
    }

    fun goBack() {
        if (pageIndex > 0) pageIndex--
    }

    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding())
    ) {
        // ── Page content (animated slide) ──
        AnimatedContent(
            targetState = pageIndex,
            transitionSpec = {
                val forward = targetState > initialState
                val enter = (if (forward) slideInHorizontally { it / 3 } else slideInHorizontally { -it / 3 }) + fadeIn(tween(280))
                val exit = (if (forward) slideOutHorizontally { -it / 3 } else slideOutHorizontally { it / 3 }) + fadeOut(tween(200))
                enter togetherWith exit
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 120.dp + navBarPadding)
        ) { idx ->
            when (PAGES[idx]) {
                SetupPage.Welcome -> WelcomePage()
                SetupPage.Ecosystem -> EcosystemPage()
                SetupPage.SignIn -> SignInPage(
                    isSignedIn = isSignedIn,
                    onContinueWithYT = { showSignInWebView = true },
                    onContinueAsGuest = ::goNext
                )
                SetupPage.Permissions -> PermissionsPage(
                    hasAudioPerm = hasAudioPerm,
                    hasNotifPerm = hasNotifPerm,
                    onRequestAudio = {
                        audioPermLauncher.launch(
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                                Manifest.permission.READ_MEDIA_AUDIO
                            else Manifest.permission.READ_EXTERNAL_STORAGE
                        )
                    },
                    onRequestNotif = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                )
                SetupPage.Theme -> ThemePage(
                    selected = selectedTheme,
                    onSelect = {
                        selectedTheme = it
                        setupPrefs.setThemeMode(it)
                    }
                )
                SetupPage.AudioQuality -> AudioQualityPage(
                    selected = selectedQuality,
                    onSelect = {
                        selectedQuality = it
                        setupPrefs.setAudioQuality(it)
                    }
                )
                SetupPage.AllDone -> AllDonePage()
            }
        }

        // ── Bottom bar ──
        SetupBottomBar(
            currentPage = currentPage,
            pageIndex = pageIndex,
            onNext = ::goNext,
            onBack = ::goBack,
            modifier = Modifier.align(Alignment.BottomCenter),
            navBarPadding = navBarPadding.value
        )

        // ── WebView sign-in overlay ──
        if (showSignInWebView) {
            SignInWebViewOverlay(
                onSignedIn = { cookie ->
                    viewModel.onUserSignedIn(cookie)
                    isSignedIn = true
                    showSignInWebView = false
                    goNext()
                },
                onDismiss = { showSignInWebView = false }
            )
        }
    }
}

// ──────────────────────────────────────────────
// Bottom navigation bar
// ──────────────────────────────────────────────

@Composable
private fun SetupBottomBar(
    currentPage: SetupPage,
    pageIndex: Int,
    onNext: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    navBarPadding: Float
) {
    val stepIndex = stepIndexOf(currentPage)
    val progressFraction by animateFloatAsState(
        targetValue = if (stepIndex != null) stepIndex / 6f else if (pageIndex == 0) 0f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "setup_progress"
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier.padding(
                start = 24.dp,
                end = 24.dp,
                top = 16.dp,
                bottom = (navBarPadding + 16).dp.coerceAtLeast(16.dp)
            )
        ) {
            // Progress bar
            if (stepIndex != null) {
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
                Spacer(Modifier.height(20.dp))
            } else if (pageIndex == PAGES.lastIndex) {
                LinearProgressIndicator(
                    progress = { 1f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
                Spacer(Modifier.height(20.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (currentPage) {
                    SetupPage.Welcome -> {
                        Text(
                            "Let's Go!",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    SetupPage.AllDone -> {
                        Spacer(Modifier.width(48.dp))
                    }
                    else -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .padding(4.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Step ${stepIndex ?: 6} of 6",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                if (currentPage == SetupPage.AllDone) {
                    Button(
                        onClick = onNext,
                        shape = RoundedCornerShape(26.dp),
                        modifier = Modifier.height(52.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Text(
                            "Start listening",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                } else {
                    FilledIconButton(
                        onClick = onNext,
                        modifier = Modifier.size(52.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "Next",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

// ──────────────────────────────────────────────
// Shared illustration composable
// ──────────────────────────────────────────────

@Composable
private fun SetupIllustration(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    containerSize: Int = 180,
    iconSize: Int = 90,
    containerAlpha: Float = 1f
) {
    Box(
        modifier = modifier
            .size(containerSize.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = containerAlpha)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(iconSize.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

// ──────────────────────────────────────────────
// Page 0 — Welcome
// ──────────────────────────────────────────────

@Composable
private fun WelcomePage() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Spacer(Modifier.weight(0.8f))

        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SetupIllustration(
                icon = Icons.Rounded.Headphones,
                containerSize = 200,
                iconSize = 110
            )
        }

        Spacer(Modifier.weight(1f))

        Text(
            "Welcome\nto Vyona.",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            lineHeight = 44.sp
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Let's set everything up for you.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(32.dp))
    }
}

// ──────────────────────────────────────────────
// Page 1 — Complete Ecosystem
// ──────────────────────────────────────────────

@Composable
private fun EcosystemPage() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Spacer(Modifier.weight(0.8f))

        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SetupIllustration(
                icon = Icons.Rounded.PlayCircle,
                containerSize = 200,
                iconSize = 110
            )
        }

        Spacer(Modifier.weight(1f))

        Text(
            "Your\nComplete\nEcosystem.",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            lineHeight = 44.sp
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Stream millions of tracks or play your local library, perfectly synced.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(32.dp))
    }
}

// ──────────────────────────────────────────────
// Page 2 — Sign In & Sync
// ──────────────────────────────────────────────

@Composable
private fun SignInPage(
    isSignedIn: Boolean,
    onContinueWithYT: () -> Unit,
    onContinueAsGuest: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Spacer(Modifier.weight(0.5f))

        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SetupIllustration(
                icon = Icons.Rounded.PlayCircle,
                containerSize = 150,
                iconSize = 80
            )
        }

        Spacer(Modifier.weight(0.8f))

        Text(
            "Sign In &\nSync.",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            lineHeight = 44.sp
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Connect your account to sync playlists, liked songs, and preferences across all your devices.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(32.dp))

        if (isSignedIn) {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "YouTube Music account connected!",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        } else {
            Button(
                onClick = onContinueWithYT,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(26.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(
                    Icons.Rounded.PlayCircle,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "Continue with YouTube Music",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }

            Spacer(Modifier.height(12.dp))

            OutlinedButton(
                onClick = onContinueAsGuest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(26.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onBackground
                )
            ) {
                Text(
                    "Continue as Guest",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

// ──────────────────────────────────────────────
// Page 3 — Enable Permissions
// ──────────────────────────────────────────────

@Composable
private fun PermissionsPage(
    hasAudioPerm: Boolean,
    hasNotifPerm: Boolean,
    onRequestAudio: () -> Unit,
    onRequestNotif: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Spacer(Modifier.weight(0.6f))

        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SetupIllustration(
                icon = Icons.Rounded.Folder,
                containerSize = 150,
                iconSize = 80
            )
        }

        Spacer(Modifier.weight(0.7f))

        Text(
            "Enable\nPermissions.",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            lineHeight = 44.sp
        )
        Spacer(Modifier.height(24.dp))

        PermissionRow(
            icon = Icons.Rounded.LibraryMusic,
            title = "Music Library",
            subtitle = "Access local audio files for offline playback.",
            isGranted = hasAudioPerm,
            onClick = onRequestAudio
        )
        Spacer(Modifier.height(10.dp))
        PermissionRow(
            icon = Icons.Rounded.Notifications,
            title = "Playback Notifications",
            subtitle = "Control music from your lock screen.",
            isGranted = hasNotifPerm,
            onClick = onRequestNotif
        )
        Spacer(Modifier.height(10.dp))
        PermissionRow(
            icon = Icons.Rounded.Queue,
            title = "Background Playback",
            subtitle = "Keep music playing while using other apps.",
            isGranted = true,
            onClick = {}
        )

        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isGranted: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = { if (!isGranted) onClick() },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (isGranted) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = if (isGranted) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                if (isGranted) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = if (isGranted) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// ──────────────────────────────────────────────
// Page 4 — Theme
// ──────────────────────────────────────────────

@Composable
private fun ThemePage(
    selected: String,
    onSelect: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Spacer(Modifier.weight(0.6f))

        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SetupIllustration(
                icon = Icons.Rounded.Palette,
                containerSize = 150,
                iconSize = 80
            )
        }

        Spacer(Modifier.weight(0.7f))

        Text(
            "Style it\nyour way.",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            lineHeight = 44.sp
        )
        Spacer(Modifier.height(24.dp))

        ThemeOptionRow(label = "System Default", mode = "system", selected = selected, onSelect = onSelect)
        Spacer(Modifier.height(10.dp))
        ThemeOptionRow(label = "Dark Mode", mode = "dark", selected = selected, onSelect = onSelect)
        Spacer(Modifier.height(10.dp))
        ThemeOptionRow(label = "Light Mode", mode = "light", selected = selected, onSelect = onSelect)

        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun ThemeOptionRow(
    label: String,
    mode: String,
    selected: String,
    onSelect: (String) -> Unit
) {
    val isSelected = selected == mode
    Card(
        onClick = { onSelect(mode) },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.width(14.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

// ──────────────────────────────────────────────
// Page 5 — Audio Quality
// ──────────────────────────────────────────────

@Composable
private fun AudioQualityPage(
    selected: String,
    onSelect: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Spacer(Modifier.weight(0.6f))

        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SetupIllustration(
                icon = Icons.Rounded.Tune,
                containerSize = 150,
                iconSize = 80
            )
        }

        Spacer(Modifier.weight(0.7f))

        Text(
            "Tune your\nsound.",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            lineHeight = 44.sp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Choose your preferred streaming quality.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))

        // Three quality tiers — values map exactly to NewPipeStreamExtractor keys
        listOf(
            Triple("Data Saver", "Low", "Saves mobile data, faster loading"),
            Triple("Normal", "Standard", "Balanced quality and data usage"),
            Triple("High", "High", "Maximum bitrate from YouTube — best sound")
        ).forEach { (internalKey, label, desc) ->
            QualityOptionRow(
                label = label,
                description = desc,
                mode = internalKey,
                selected = selected,
                onSelect = onSelect
            )
            Spacer(Modifier.height(10.dp))
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun QualityOptionRow(
    label: String,
    description: String,
    mode: String,
    selected: String,
    onSelect: (String) -> Unit
) {
    val isSelected = selected == mode
    Card(
        onClick = { onSelect(mode) },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isSelected) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

// ──────────────────────────────────────────────
// Page 6 — All Done
// ──────────────────────────────────────────────

@Composable
private fun AllDonePage() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Center
    ) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SetupIllustration(
                icon = Icons.Rounded.Star,
                containerSize = 180,
                iconSize = 95
            )
        }
        Spacer(Modifier.height(48.dp))
        Text(
            "You're\nall set!",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            lineHeight = 44.sp
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Vyona is ready. Tap below to start listening to your music.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ──────────────────────────────────────────────
// Sign-In WebView Overlay
// ──────────────────────────────────────────────

@Composable
private fun SignInWebViewOverlay(
    onSignedIn: (String) -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        @Suppress("DEPRECATION")
                        databaseEnabled = true
                        userAgentString =
                            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            val cookies = CookieManager.getInstance().getCookie(url ?: "")
                            if (cookies?.contains("LOGIN_INFO") == true ||
                                cookies?.contains("__Secure-3PSID") == true ||
                                url?.contains("music.youtube.com") == true
                            ) {
                                CookieManager.getInstance()
                                    .getCookie("https://music.youtube.com")
                                    ?.let { c ->
                                        if (c.isNotEmpty()) {
                                            onSignedIn(c)
                                        }
                                    }
                            }
                        }
                    }
                    loadUrl("https://accounts.google.com/signin/v2/identifier?service=youtube")
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        Surface(
            modifier = Modifier
                .padding(16.dp)
                .align(Alignment.TopStart)
                .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 4.dp
        ) {
            androidx.compose.material3.IconButton(onClick = onDismiss) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Close sign-in",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
