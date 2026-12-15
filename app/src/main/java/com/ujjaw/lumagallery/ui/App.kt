package com.ujjaw.lumagallery.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.ujjaw.lumagallery.data.MediaLib
import com.ujjaw.lumagallery.data.SettingsStore
import com.ujjaw.lumagallery.ui.components.BiometricGate
import com.ujjaw.lumagallery.ui.components.MergeUndoHost
import com.ujjaw.lumagallery.ui.components.requireUnlock
import com.ujjaw.lumagallery.ui.screens.AlbumDetailScreen
import com.ujjaw.lumagallery.ui.screens.CleanupScreen
import com.ujjaw.lumagallery.ui.screens.AlbumsScreen
import com.ujjaw.lumagallery.ui.screens.DuplicatesScreen
import com.ujjaw.lumagallery.ui.screens.EditorScreen
import com.ujjaw.lumagallery.ui.screens.FavoritesScreen
import com.ujjaw.lumagallery.ui.screens.HiddenScreen
import com.ujjaw.lumagallery.ui.screens.MemoryScreen
import com.ujjaw.lumagallery.ui.screens.MergeSuggestionsScreen
import com.ujjaw.lumagallery.ui.screens.NameReviewScreen
import com.ujjaw.lumagallery.ui.screens.PersonScreen
import com.ujjaw.lumagallery.ui.screens.PeopleScreen
import com.ujjaw.lumagallery.ui.screens.PhotosScreen
import com.ujjaw.lumagallery.ui.screens.SearchScreen
import com.ujjaw.lumagallery.ui.screens.SettingsScreen
import com.ujjaw.lumagallery.ui.screens.StorageScreen
import com.ujjaw.lumagallery.ui.screens.TrashScreen
import com.ujjaw.lumagallery.ui.screens.TrimVideoScreen
import com.ujjaw.lumagallery.ui.screens.UserAlbumScreen
import com.ujjaw.lumagallery.ui.screens.ViewerScreen

private val MAIN_ROUTES = setOf("photos", "albums", "search", "people")

fun hasMediaPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= 33) {
        val img = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
        val vid = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        val partial = Build.VERSION.SDK_INT >= 34 &&
            ContextCompat.checkSelfPermission(context, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED") == PackageManager.PERMISSION_GRANTED
        img || vid || partial
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }
}

@Composable
fun App() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasMediaPermission(context)) }

    // "Lock the app" re-arms every time the app leaves the foreground, so a
    // handed-over phone does not open on your photos.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) BiometricGate.unlocked = false
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    when {
        !granted -> PermissionScreen { granted = hasMediaPermission(context) }
        SettingsStore.appLock && !BiometricGate.unlocked -> LockScreen(context)
        else -> MainNav()
    }
}

@Composable
private fun LockScreen(context: Context) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(64.dp)
        )
        Text(
            "Luma Gallery is locked",
            color = Color.White,
            fontSize = 20.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 14.dp)
        )
        Text(
            "Your photos stay on this phone. Unlock to open them.",
            color = Color.Gray,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp)
        )
        Button(
            onClick = {
                requireUnlock(
                    context,
                    subtitle = "Unlock Luma Gallery",
                    force = true
                ) { BiometricGate.unlocked = true }
            },
            modifier = Modifier.padding(top = 22.dp)
        ) { Text("Unlock") }
    }
}


@Composable
private fun PermissionScreen(onResult: () -> Unit) {
    val context = LocalContext.current
    val perms = buildList {
        add(Manifest.permission.READ_MEDIA_IMAGES)
        add(Manifest.permission.READ_MEDIA_VIDEO)
        if (Build.VERSION.SDK_INT >= 34) add("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        if (Build.VERSION.SDK_INT < 33) add(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }.toTypedArray()

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        onResult()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.PhotoLibrary,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp)
        )
        Text(
            "Access your photos",
            color = Color.White,
            fontSize = 22.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp)
        )
        Text(
            "Luma Gallery needs permission to read your photos and videos. " +
                "Nothing is uploaded anywhere — everything stays on your phone.",
            color = Color.Gray,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp)
        )
        Button(
            onClick = { launcher.launch(perms) },
            modifier = Modifier.padding(top = 24.dp)
        ) {
            Text("Allow access")
        }
        TextButton(
            onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                )
            }
        ) {
            Text("Open settings", color = Color.Gray)
        }
    }
}

@Composable
private fun MainNav() {
    val context = LocalContext.current
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "photos"

    // A shortcut may have launched the app (or asked while it was already open).
    // `pending` is snapshot state, so re-observation covers onNewIntent too.
    val pendingRoute = StartRoute.pending
    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            StartRoute.consume()
            if (pendingRoute != "photos") {
                nav.navigate(pendingRoute) { launchSingleTop = true }
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        MediaLib.refresh(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) MediaLib.refresh(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        NavHost(
            nav,
            startDestination = "photos",
            modifier = Modifier.fillMaxSize(),
            // Soft, quick fade for every screen. Compose follows the phone's
            // "remove animations" setting, so these turn off when asked.
            enterTransition = { fadeIn(tween(200)) + scaleIn(initialScale = 0.985f, animationSpec = tween(200)) },
            exitTransition = { fadeOut(tween(120)) },
            popEnterTransition = { fadeIn(tween(180)) },
            popExitTransition = { fadeOut(tween(120)) }
        ) {
            composable("photos") { PhotosScreen(nav) }
            composable("albums") { AlbumsScreen(nav) }
            composable("search") { SearchScreen(nav) }
            composable("people") { PeopleScreen(nav) }
            composable("favorites") { FavoritesScreen(nav) }
            composable("trash") { TrashScreen(nav) }
            composable("hidden") { HiddenScreen(nav) }
            composable("settings") { SettingsScreen(nav) }
            composable("album/{bucketId}") { e ->
                AlbumDetailScreen(nav, e.arguments?.getString("bucketId")?.toLongOrNull() ?: 0L)
            }
            composable("ualbum/{id}") { e ->
                UserAlbumScreen(nav, e.arguments?.getString("id")?.toLongOrNull() ?: -1L)
            }
            composable("duplicates") { DuplicatesScreen(nav) }
            composable("cleanup") { CleanupScreen(nav) }
            composable("storage") { StorageScreen(nav) }
            composable("person/{id}") { e ->
                PersonScreen(nav, e.arguments?.getString("id")?.toLongOrNull() ?: -1L)
            }
            composable("memory") { MemoryScreen(nav) }
            composable("name_review") { NameReviewScreen(nav) }
            composable("merge_review") { MergeSuggestionsScreen(nav) }
            composable(
                "viewer/{index}",
                // The photo grows in from slightly smaller and shrinks back out,
                // like it is lifted off the grid and put back.
                enterTransition = {
                    fadeIn(tween(180)) + scaleIn(initialScale = 0.92f, animationSpec = tween(220))
                },
                popExitTransition = {
                    fadeOut(tween(150)) + scaleOut(targetScale = 0.92f, animationSpec = tween(200))
                }
            ) { e ->
                ViewerScreen(nav, e.arguments?.getString("index")?.toIntOrNull() ?: 0)
            }
            composable("editor/{id}") { e ->
                EditorScreen(nav, e.arguments?.getString("id")?.toLongOrNull() ?: -1L)
            }
            composable("trim/{id}") { e ->
                TrimVideoScreen(nav, e.arguments?.getString("id")?.toLongOrNull() ?: -1L)
            }
        }

        // Undo after a merge is offered on every screen, because the merge may
        // happen in People, on one person's page, or in the naming queue.
        MergeUndoHost(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (route in MAIN_ROUTES) 104.dp else 8.dp)
        )

        if (route in MAIN_ROUTES) {
            // Floating glass pill. It sits over the photos so the grid shows
            // through its soft translucent layer. Android has no cheap true
            // backdrop blur, so this uses layered translucency and a light edge.
            val barShape = RoundedCornerShape(26.dp)
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .fillMaxWidth()
                    .clip(barShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xD91E1E28), Color(0xD90D0D12))
                        )
                    )
                    .border(1.dp, Color(0x26FFFFFF), barShape)
                    .padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                NavTab("Photos", route == "photos", Icons.Filled.PhotoLibrary, Icons.Outlined.PhotoLibrary) {
                    nav.navigate("photos") { launchSingleTop = true; popUpTo("photos") { inclusive = false } }
                }
                NavTab("Albums", route == "albums", Icons.Filled.Collections, Icons.Outlined.Collections) {
                    nav.navigate("albums") { launchSingleTop = true; popUpTo("photos") { saveState = true } }
                }
                NavTab("Search", route == "search", Icons.Filled.Search, Icons.Outlined.Search) {
                    nav.navigate("search") { launchSingleTop = true; popUpTo("photos") { saveState = true } }
                }
                NavTab("People", route == "people", Icons.Filled.People, Icons.Outlined.People) {
                    nav.navigate("people") { launchSingleTop = true; popUpTo("photos") { saveState = true } }
                }
            }
        }
    }
}

/** One tab in the floating glass bar. */
@Composable
private fun NavTab(
    label: String,
    selected: Boolean,
    filled: ImageVector,
    outlined: ImageVector,
    onClick: () -> Unit
) {
    val tint = if (selected) Color(0xFF9DB8FF) else Color(0xFF82879A)
    Column(
        Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            if (selected) filled else outlined,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(label, color = tint, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
    }
}
