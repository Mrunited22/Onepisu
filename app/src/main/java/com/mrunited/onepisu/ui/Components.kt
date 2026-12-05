package com.mrunited.onepisu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
                Text(
                    text = service.name.take(1).uppercase(),
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = service.name,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Text(
                    text = "${accounts.size}/100 slot",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
            IconButton(
                onClick = onAddSlot,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .border(1.5.dp, GoldAccent, CircleShape)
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
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(badgeColor)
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
                imageVector = if (account.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                contentDescription = "Favorit",
                tint = if (account.isFavorite) GoldAccent else TextSecondary,
                modifier = Modifier
                    .size(20.dp)
                    .clickable { onToggleFav() }
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.horizontalGradient(listOf(CoralOrange, GoldAccent)))
                    .clickable { onOpen() }
                    .padding(vertical = 8.dp)
            ) {
                Text(
                    text = "BUKA",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp
                )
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
                Icon(
                    imageVector = Icons.Default.MoreHoriz,
                    contentDescription = "Menu",
                    tint = GoldAccent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun AboutOnepisuDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NavyCard,
        title = { Text("Onepisu v1.0.0", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                text = "Semua AI, Sosmed & Gmail dalam satu aplikasi tanpa server.\n\n" +
                    "• Multi-Akun (Cookie-Swap): Klik + untuk membuat hingga 100 slot per layanan. Setiap slot menyimpan sesi cookie-nya secara lokal.\n\n" +
                    "• Split Screen (55% / 45%): Di dalam browser, tekan ikon Split untuk membuka Google di bagian bawah sambil berbagi sesi login.\n\n" +
                    "• Tips Gmail & AI: User-Agent sudah disamarkan sebagai Chrome agar login Google & Cloudflare lebih lancar. Jika suatu saat login Google ditolak, login lewat browser PC/HP lalu pakai fitur Import Cookie di menu '...'.\n\n" +
                    "• Sync Offline: Gunakan Export/Import Sync JSON di tab Akun untuk memindahkan seluruh profil dan cookie ke HP lain.",
                color = TextSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("TUTUP", color = GoldAccent)
            }
        }
    )
}
