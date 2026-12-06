package dev.konzumik.mobstraw

import android.Manifest
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import dev.konzumik.mobstraw.ui.MobstrawApp
import dev.konzumik.mobstraw.ui.MobstrawTheme
import dev.konzumik.mobstraw.ui.Pal
import dev.konzumik.mobstraw.ui.PermissionScreen
import dev.konzumik.mobstraw.ui.rememberScheme
import dev.konzumik.mobstraw.ui.schemeFor

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        // start in the chosen colours, not with a fade from Strawberry's red
        Pal.scheme = schemeFor(this, vm.themeSource, vm.palette, vm.themeAccent, vm.themeBg)
        setContent {
            MobstrawTheme(rememberScheme(vm)) {
                if (vm.hasPermission) MobstrawApp(vm) else PermissionScreen { askPermissions.launch(PERMISSIONS) }
            }
        }
        vm.refresh()
        if (!vm.hasPermission) askPermissions.launch(PERMISSIONS)
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }

    private companion object {
        val PERMISSIONS =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(MainViewModel.AUDIO_PERMISSION, Manifest.permission.POST_NOTIFICATIONS)
            else arrayOf(MainViewModel.AUDIO_PERMISSION)
    }
}
