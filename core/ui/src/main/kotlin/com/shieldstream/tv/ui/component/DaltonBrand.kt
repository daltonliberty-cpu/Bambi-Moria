package com.shieldstream.tv.ui.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.ui.R

@Composable
fun DaltonBrand(
    modifier: Modifier = Modifier,
    markSize: Dp = 56.dp,
    @Suppress("UNUSED_PARAMETER") nameSize: TextUnit = 18.sp,
) {
    Image(painterResource(R.drawable.dalton_mark), contentDescription = "D+", modifier = modifier.size(markSize))
}
