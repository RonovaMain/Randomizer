@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.ronova.randomizer.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import dev.ronova.randomizer.MainVm
import dev.ronova.randomizer.data.*

@Composable
fun MainScreen(vm: MainVm, nav: NavHostController) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val stages by vm.stages.collectAsStateWithLifecycle()
    val elements by vm.elements.collectAsStateWithLifecycle()
    val fb = vm.feedback
    val account = vm.currentAccount
    var menuOpen by remember { mutableStateOf(false) }
    var accountsOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Randomizer", fontWeight = FontWeight.Bold)
                        Text(
                            account.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    // тап по аватарке — меню профилей
                    IconButton(onClick = { accountsOpen = true }) {
                        AccountAvatar(vm, account, 32.dp)
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "Меню") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("История") },
                                leadingIcon = { Icon(Icons.Default.History, null) },
                                onClick = { menuOpen = false; nav.goTo("history") },
                            )
                            DropdownMenuItem(
                                text = { Text("Экспорт и импорт") },
                                leadingIcon = { Icon(Icons.Default.SwapHoriz, null) },
                                onClick = { menuOpen = false; nav.goTo("transfer") },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Вибрация") },
                                leadingIcon = { Icon(Icons.Default.Vibration, null) },
                                trailingIcon = { Switch(checked = fb.vibration, onCheckedChange = null) },
                                onClick = { fb.updateVibration(!fb.vibration) },
                            )
                            DropdownMenuItem(
                                text = { Text("Звук") },
                                leadingIcon = { Icon(if (fb.sound) Icons.Default.VolumeUp else Icons.Default.VolumeOff, null) },
                                trailingIcon = { Switch(checked = fb.sound, onCheckedChange = null) },
                                onClick = { fb.updateSound(!fb.sound) },
                            )
                        }
                    }
                },
            )
        },
    ) { pad ->
        BoxWithConstraints(Modifier.padding(pad).fillMaxSize()) {
            val wide = maxWidth >= 720.dp
            if (wide) {
                Row(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalArrangement = Arrangement.spacedBy(32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Wheel(List(8) { "" }, { 0f }, Modifier.weight(1f).aspectRatio(1f))
                    Controls(vm, nav, categories, stages, elements, Modifier.weight(1f).verticalScroll(rememberScrollState()))
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Wheel(List(8) { "" }, { 0f }, Modifier.widthIn(max = 220.dp).fillMaxWidth().aspectRatio(1f))
                    Controls(vm, nav, categories, stages, elements, Modifier.fillMaxWidth())
                }
            }
        }
    }

    if (accountsOpen) AccountSheet(vm) { accountsOpen = false }
}

@Composable
private fun Controls(
    vm: MainVm,
    nav: NavHostController,
    categories: List<CategoryEntity>,
    stages: List<StageEntity>,
    elements: List<ElementEntity>,
    modifier: Modifier,
) {
    val ctx = LocalContext.current
    val category = categories.firstOrNull { it.id == vm.selectedCategoryId }
    val activeIds = category?.activeStageIds?.csv()?.toSet() ?: emptySet()
    val activeStages = stages.filter { it.id in activeIds }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (categories.isEmpty()) {
            Text(
                "Категорий пока нет. Создайте категорию в Редакторе (вкладка «Категории»).",
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            Picker("Категория", category?.name ?: "", categories.map { it.id to it.name }) { id ->
                categories.firstOrNull { it.id == id }?.let { vm.selectCategory(it) }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = vm.mode == "CASCADE",
                    onClick = { vm.mode = "CASCADE" },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) { Text("Каскад") }
                SegmentedButton(
                    selected = vm.mode == "SINGLE",
                    onClick = { vm.mode = "SINGLE" },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) { Text("Одиночный") }
            }
            if (vm.mode == "SINGLE") {
                val current = stages.firstOrNull { it.id == vm.singleStageId } ?: activeStages.firstOrNull()
                Picker("Этап", current?.name ?: "—", stages.map { it.id to it.name }) { vm.singleStageId = it }
            } else if (activeStages.isEmpty()) {
                Text("В категории нет активных этапов.", style = MaterialTheme.typography.bodyMedium)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    activeStages.forEachIndexed { i, st ->
                        AssistChip(onClick = {}, label = { Text("${i + 1}. ${st.name}") })
                    }
                }
            }
            Text(
                "Активных элементов: ${elements.count { it.active }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Button(
            onClick = {
                val err = vm.startSession()
                if (err != null) Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show() else nav.goTo("spin")
            },
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Icon(Icons.Default.Casino, null)
            Spacer(Modifier.width(8.dp))
            Text("Крутить", fontSize = 18.sp)
        }

        // Редактор — на видном месте; история и перенос уехали в меню «⋮»
        FilledTonalButton(
            onClick = { nav.goTo("editor") },
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Icon(Icons.Default.Tune, null)
            Spacer(Modifier.width(8.dp))
            Text("Редактор")
        }
    }
}
