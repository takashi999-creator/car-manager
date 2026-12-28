package app.carmanager

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key

/** 画面の種類。 */
sealed interface Nav {
    data object Home : Nav
    data object Memories : Nav
    data object Settings : Nav
    data object Points : Nav
    data class CarEdit(val carId: String?, val memory: Boolean = false) : Nav
    data class Memory(val carId: String) : Nav
    data class Studio(val carId: String?) : Nav
    data class Shaken(val carId: String) : Nav
    data class Specs(val carId: String) : Nav
    data class Diag(val carId: String) : Nav
    data class CarDetail(val carId: String) : Nav
    data class RecList(val carId: String, val cat: Category) : Nav
    data class RecEdit(val carId: String, val cat: Category, val recId: String?) : Nav
    data class Accident(val carId: String, val recId: String?) : Nav
}

class Navigator(private val stack: MutableList<Nav>) {
    val current: Nav get() = stack.last()
    val canBack get() = stack.size > 1
    fun go(n: Nav) { stack.add(n) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    /** 編集画面から保存して戻るときなど、今の画面を置き換える。 */
    fun replace(n: Nav) { stack[stack.lastIndex] = n }
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }
}

class MainActivity : ComponentActivity() {
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        ensureChannel(this)
        Scheduler.scheduleDaily(this)
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { AppTheme { App() } }
    }
}

@Composable
fun App() {
    val stack = remember { mutableStateListOf<Nav>(Nav.Home) }
    val nav = remember { Navigator(stack) }
    BackHandler(enabled = stack.size > 1) { nav.back() }
    val s = stack.last()
    key(s, stack.size) { Route(nav, s) }
}

@Composable
private fun Route(nav: Navigator, s: Nav) {
    when (s) {
        Nav.Home -> HomeScreen(nav)
        Nav.Memories -> MemoriesScreen(nav)
        Nav.Settings -> SettingsScreen(nav)
        Nav.Points -> PointsScreen(nav)
        is Nav.CarEdit -> CarEditScreen(nav, s.carId, s.memory)
        is Nav.Memory -> MemoryScreen(nav, s.carId)
        is Nav.Studio -> StudioScreen(nav, s.carId)
        is Nav.Shaken -> ShakenScreen(nav, s.carId)
        is Nav.Specs -> SpecScreen(nav, s.carId)
        is Nav.Diag -> DiagScreen(nav, s.carId)
        is Nav.CarDetail -> CarDetailScreen(nav, s.carId)
        is Nav.RecList -> RecListScreen(nav, s.carId, s.cat)
        is Nav.RecEdit -> RecEditScreen(nav, s.carId, s.cat, s.recId)
        is Nav.Accident -> AccidentScreen(nav, s.carId, s.recId)
    }
}
