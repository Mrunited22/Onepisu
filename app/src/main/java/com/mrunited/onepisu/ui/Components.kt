package com.mrunited.onepisu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mrunited.onepisu.model.AccountSlot
import com.mrunited.onepisu.model.ServiceDef
import com.mrunited.onepisu.ui.theme.*

@Composable
fun ServiceGroupCard(
    service: ServiceDef,
    accounts: List<AccountSlot>,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onAddSlot: () -> Unit,
    onOpenAccount: (AccountSlot) -> Unit,
    onToggleFavorite: (AccountSlot) -> Unit,
    onMoreClick: (AccountSlot) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(NavyCard)
            .border(1.dp, NavyBorder, RoundedCornerShape(18.dp))
            .padding(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleExpand() }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(service.badgeColorHex))
            ) {
                Text(service.name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(service.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("${accounts.size}/100 slot", color = TextSecondary, fontSize = 12.sp)
            }
            IconButton(
                onClick = onAddSlot,
                modifier = Modifier.size(34.dp).clip(CircleShape).border(1.5.dp, GoldAccent, CircleShape)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Tambah Slot", tint = GoldAccent, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = TextSecondary
            )
        }

        if (isExpanded && accounts.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            val rows = accounts.chunked(2)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { acc ->
                            Box(modifier = Modifier.weight(1f)) {
                                AccountCard(
                                    account = acc,
                                    badgeColor = Color(service.badgeColorHex),
                                    badgeLetter = service.name.take(1).uppercase(),
                                    onOpen = { onOpenAccount(acc) },
                                    onToggleFav = { onToggleFavorite(acc) },
                                    onMore = { onMoreClick(acc) }
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
fun AccountCard(
    account: AccountSlot,
    badgeColor: Color,
    badgeLetter: String,
    onOpen: () -> Unit,
    onToggleFav: () -> Unit,
    onMore: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(NavyCardInner)
            .border(1.dp, NavyBorder, RoundedCornerShape(14.dp))
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(badgeColor)
            ) {
                Text(badgeLetter, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = account.label,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = "Favorit",
                tint = if (account.isFavorite) GoldAccent else NavyBorder,
                modifier = Modifier.size(20.dp).clickable { onToggleFav() }
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.horizontalGradient(listOf(CoralOrange, GoldAccent)))
                    .clickable { onOpen() }
                    .padding(vertical = 8.dp)
            ) {
                Text("BUKA", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavyCard)
                    .border(1.dp, NavyBorder, RoundedCornerShape(10.dp))
                    .clickable { onMore() }
            ) {
                Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = GoldAccent, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun AboutOnepisuDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NavyCard,
        title = { Text("Onepisu v1.7.0 Ngebut", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                text = "Semua AI, Sosmed & Gmail dalam satu aplikasi tanpa server.\n\n" +
                    "• Multi-Akun (Cookie-Swap): Klik + untuk membuat hingga 100 slot per layanan.\n\n" +
                    "• Mode Normal Ngebut: tanpa VPN/SSH, buka akun langsung seperti aplikasi multi-akun biasa. Akun terakhir tetap hidup di memori, dibuka lagi langsung tampil.\n\n" +
                    "• Fullscreen & Split Screen: Di dalam browser, tekan tombol Full untuk layar penuh 100% atau Split untuk Google 55%/45%.\n\n" +
                    "• Sync Offline: Export Sync terenkripsi password, pindah HP tinggal Import dan masukkan password. File lama tetap bisa diimport.",
                color = TextSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("TUTUP", color = GoldAccent) }
        }
    )
}
