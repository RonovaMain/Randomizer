@file:OptIn(ExperimentalMaterial3Api::class)

package dev.ronova.randomizer.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.ronova.randomizer.MainVm
import dev.ronova.randomizer.data.Account

private fun Account.initial(): String = name.trim().firstOrNull()?.uppercase() ?: "?"

/** Круглая аватарка профиля: фото, а если его нет — первая буква имени. */
@Composable
fun AccountAvatar(vm: MainVm, account: Account, size: Dp, modifier: Modifier = Modifier) {
    val av = account.avatar
    AvatarBox(size, modifier) {
        if (av != null) {
            AsyncImage(
                model = vm.avatarFile(av),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                account.initial(),
                fontSize = (size.value * 0.45f).sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun AvatarBox(size: Dp, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** Меню профилей: переключение, создание, правка и удаление. */
@Composable
fun AccountSheet(vm: MainVm, onDismiss: () -> Unit) {
    val accounts = vm.accounts
    val currentId = vm.currentAccount.id
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Account?>(null) }
    var deleting by remember { mutableStateOf<Account?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp),
        ) {
            Text(
                "Профили",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Text(
                "У каждого профиля свои категории, списки, история и настройки.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
            )
            accounts.forEach { acc ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            vm.switchAccount(acc.id)
                            onDismiss()
                        }
                        .padding(start = 24.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccountAvatar(vm, acc, 44.dp)
                    Spacer(Modifier.width(16.dp))
                    Text(
                        acc.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (acc.id == currentId) {
                        Icon(Icons.Default.Check, "Текущий профиль", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { editing = acc }) { Icon(Icons.Default.Edit, "Изменить") }
                    if (accounts.size > 1) {
                        IconButton(onClick = { deleting = acc }) { Icon(Icons.Default.Delete, "Удалить") }
                    }
                }
            }
            FilledTonalButton(
                onClick = { creating = true },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(8.dp))
                Text("Создать профиль")
            }
        }
    }

    if (creating) {
        AccountDialog(vm, null, { creating = false }) { name, uri, _ ->
            vm.createAccount(name, uri)
            creating = false
            onDismiss()
        }
    }
    editing?.let { acc ->
        AccountDialog(vm, acc, { editing = null }) { name, uri, remove ->
            vm.updateAccount(acc.id, name, uri, remove)
            editing = null
        }
    }
    deleting?.let { acc ->
        ConfirmDialog(
            "Удалить профиль?",
            "«${acc.name}» будет удалён вместе со всеми его категориями, списками, историей и фото. Это нельзя отменить.",
            "Удалить",
            { deleting = null },
        ) {
            vm.deleteAccount(acc.id)
            deleting = null
        }
    }
}

@Composable
private fun AccountDialog(
    vm: MainVm,
    initial: Account?,
    onDismiss: () -> Unit,
    onSave: (name: String, avatar: Uri?, removeAvatar: Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var picked by remember { mutableStateOf<Uri?>(null) }
    var removed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            picked = uri
            removed = false
        }
    }
    val savedAvatar = if (removed) null else initial?.avatar
    val hasAvatar = picked != null || savedAvatar != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новый профиль" else "Профиль") },
        text = {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AvatarBox(96.dp, Modifier.clickable { picker.launch("image/*") }) {
                    val p = picked
                    if (p != null) {
                        AsyncImage(p, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else if (savedAvatar != null) {
                        AsyncImage(vm.avatarFile(savedAvatar), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else {
                        Text(
                            name.trim().firstOrNull()?.uppercase() ?: "?",
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { picker.launch("image/*") }) { Text(if (hasAvatar) "Другое фото" else "Выбрать фото") }
                    if (hasAvatar) {
                        TextButton(onClick = { picked = null; removed = true }) { Text("Убрать") }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Название профиля") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim(), picked, removed) }) {
                Text(if (initial == null) "Создать" else "Сохранить")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
