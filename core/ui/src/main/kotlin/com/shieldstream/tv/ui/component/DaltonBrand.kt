package com.shieldstream.tv.ui.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.ui.R

@Composable
fun DaltonBrand(
    modifier: Modifier = Modifier,
    markSize: Dp = 40.dp,
    nameSize: TextUnit = 18.sp,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Image(painterResource(R.drawable.dalton_mark), contentDescription = null, modifier = Modifier.size(markSize))
        Text("Dalton+", color = Color.White, fontSize = nameSize, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
    }
}
