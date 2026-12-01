package com.example.sudoku.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.sudoku.engine.Difficulty
import com.example.ui.theme.LocalSudokuBoardColors

@Composable
fun Difficulty.accentColor(): Color {
    val colors = LocalSudokuBoardColors.current
    return when (this) {
        Difficulty.EASY -> colors.easyAccent
        Difficulty.MEDIUM -> colors.mediumAccent
        Difficulty.HARD -> colors.hardAccent
    }
}

@Composable
fun Difficulty.containerColor(): Color {
    val colors = LocalSudokuBoardColors.current
    return when (this) {
        Difficulty.EASY -> colors.easyContainer
        Difficulty.MEDIUM -> colors.mediumContainer
        Difficulty.HARD -> colors.hardContainer
    }
}

@Composable
fun ToughnessPips(
    difficulty: Difficulty,
    modifier: Modifier = Modifier
) {
    val activeColor = difficulty.accentColor()
    val inactiveColor = activeColor.copy(alpha = 0.22f)

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        val heights = listOf(8.dp, 12.dp, 16.dp)
        for (i in 1..3) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(heights[i - 1])
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (i <= difficulty.levelRank) activeColor else inactiveColor)
            )
        }
    }
}
