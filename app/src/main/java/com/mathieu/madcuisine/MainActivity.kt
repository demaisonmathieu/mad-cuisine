package com.mathieu.madcuisine

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.mathieu.madcuisine.ui.CookScreen
import com.mathieu.madcuisine.ui.DriveScreen
import com.mathieu.madcuisine.ui.HouseholdScreen
import com.mathieu.madcuisine.ui.MadTheme
import com.mathieu.madcuisine.ui.MealsScreen
import com.mathieu.madcuisine.ui.Night
import com.mathieu.madcuisine.ui.RecipesScreen
import com.mathieu.madcuisine.ui.ShoppingScreen
import com.mathieu.madcuisine.ui.WeekScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent { MadTheme { AppRoot(vm) } }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    WEEK("Semaine", Icons.Filled.CalendarMonth),
    COOK("Cuisine", Icons.Filled.Restaurant),
    SHOP("Courses", Icons.Filled.ShoppingCart),
    JOURNAL("Journal", Icons.Filled.MenuBook),
    HOME("Foyer", Icons.Filled.Groups),
}

@Composable
private fun AppRoot(vm: AppViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.WEEK) }
    var recipes by rememberSaveable { mutableStateOf(false) }
    var drive by rememberSaveable { mutableStateOf(false) }
    var drivePromos by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = recipes || tab != Tab.WEEK) {
        if (recipes) recipes = false else tab = Tab.WEEK
    }
    if (drive) {
        // Plein écran : le site du drive a besoin de toute la place
        Box(Modifier.fillMaxSize().background(Night.Bg).systemBarsPadding().imePadding()) {
            DriveScreen(vm, onBack = { drive = false; drivePromos = false }, openPromos = drivePromos)
        }
    } else Scaffold(
        containerColor = Night.Bg,
        bottomBar = {
            NavigationBar(containerColor = Night.Surface) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t && !recipes,
                        onClick = { tab = t; recipes = false },
                        icon = { Icon(t.icon, t.label) },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Night.Bg,
                            indicatorColor = Night.Accent,
                            selectedTextColor = Night.AccentText,
                            unselectedIconColor = Night.Muted,
                            unselectedTextColor = Night.Muted,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (recipes) {
                RecipesScreen(vm, onBack = { recipes = false })
            } else when (tab) {
                Tab.WEEK -> WeekScreen(vm, openRecipes = { recipes = true }, openCook = { tab = Tab.COOK }, openHousehold = { tab = Tab.HOME })
                Tab.COOK -> CookScreen(vm)
                Tab.SHOP -> ShoppingScreen(vm, openDrive = { drive = true }, openPromos = { drivePromos = true; drive = true })
                Tab.JOURNAL -> MealsScreen(vm)
                Tab.HOME -> HouseholdScreen(vm, openRecipes = { recipes = true })
            }
        }
    }
}
