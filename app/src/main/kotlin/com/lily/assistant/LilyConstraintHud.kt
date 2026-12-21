package com.lily.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.constraintlayout.compose.ConstraintLayout
import androidx.constraintlayout.compose.Dimension

/**
 * Jetpack Compose + AndroidX ConstraintLayout দিয়ে তৈরি লিলি কন্ট্রোল ও স্ট্যাটাস কার্ড।
 * উপাদানগুলো একে অপরের সাপেক্ষে (উপরে, নিচে, ডানে, বামে) ConstraintLayout দিয়ে আটকে দেওয়া হয়েছে।
 */
@Composable
fun LilyConstraintStatusBar(
    isPaused: Boolean,
    browserActive: Boolean,
    onQuickDownload: () -> Unit,
    onOpenAgents: () -> Unit,
    modifier: Modifier = Modifier
) {
    ConstraintLayout(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF14122A), RoundedCornerShape(16.dp))
            .border(1.dp, Color(0xFF3B2F7A), RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        val (titleRef, badgeRef, infoRef, dlBtnRef, agentsBtnRef) = createRefs()

        Text(
            text = "লিলি কন্ট্রোল ও ব্রাউজার হাব",
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            modifier = Modifier.constrainAs(titleRef) {
                top.linkTo(parent.top)
                start.linkTo(parent.start)
                end.linkTo(badgeRef.start, margin = 8.dp)
                width = Dimension.fillToConstraints
            }
        )

        Surface(
            color = if (isPaused) Color(0x33F59E0B) else Color(0x3310B981),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.constrainAs(badgeRef) {
                top.linkTo(parent.top)
                end.linkTo(parent.end)
            }
        ) {
            Text(
                text = if (isPaused) "কল/মাইক পজ" else "সক্রিয়",
                fontSize = 12.sp,
                color = if (isPaused) Color(0xFFFBBF24) else Color(0xFF34D399),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        Text(
            text = if (browserActive) {
                "ব্যাকগ্রাউন্ড ব্রাউজার ও ডাউনলোডার রেডি"
            } else {
                "লিলি হাব চালু আছে"
            },
            fontSize = 13.sp,
            color = Color(0xFFB9B7D6),
            modifier = Modifier.constrainAs(infoRef) {
                top.linkTo(titleRef.bottom, margin = 6.dp)
                start.linkTo(parent.start)
                end.linkTo(parent.end)
                width = Dimension.fillToConstraints
            }
        )

        OutlinedButton(
            onClick = onQuickDownload,
            modifier = Modifier.constrainAs(dlBtnRef) {
                top.linkTo(infoRef.bottom, margin = 12.dp)
                start.linkTo(parent.start)
                end.linkTo(agentsBtnRef.start, margin = 8.dp)
                width = Dimension.fillToConstraints
            }
        ) {
            Text("ডাউনলোড টুল", maxLines = 1)
        }

        Button(
            onClick = onOpenAgents,
            modifier = Modifier.constrainAs(agentsBtnRef) {
                top.linkTo(infoRef.bottom, margin = 12.dp)
                end.linkTo(parent.end)
            }
        ) {
            Text("এজেন্টস", maxLines = 1)
        }
    }
}
