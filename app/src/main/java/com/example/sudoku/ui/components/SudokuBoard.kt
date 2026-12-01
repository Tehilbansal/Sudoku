package com.example.sudoku.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.sudoku.engine.SudokuCell
import com.example.sudoku.engine.SudokuGenerator
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalSudokuBoardColors

@Composable
fun SudokuBoard(
    cells: List<SudokuCell>,
    selectedIndex: Int?,
    conflictIndices: Set<Int>,
    onCellClick: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (cells.size != 81) return

    val boardColors = LocalSudokuBoardColors.current
    val selectedCell = selectedIndex?.let { cells.getOrNull(it) }
    val selectedValue = selectedCell?.value?.takeIf { it != 0 }
    val boardShape = RoundedCornerShape(12.dp)

    Surface(
        modifier = modifier
            .aspectRatio(1f)
            .testTag("sudoku_board"),
        shape = boardShape,
        color = boardColors.boardBackground,
        tonalElevation = 2.dp,
        shadowElevation = 4.dp
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clip(boardShape)
                .drawWithContent {
                    drawContent()

                    val width = size.width
                    val height = size.height
                    val cellW = width / 9f
                    val cellH = height / 9f
                    val thinStroke = 1.dp.toPx()
                    val boldStroke = 2.2.dp.toPx()
                    val outerStroke = 2.6.dp.toPx()

                    // Draw fine cell dividers first, then crisp 3x3 subgrid lines on top.
                    for (i in 1 until 9) {
                        if (i % 3 != 0) {
                            val x = cellW * i
                            val y = cellH * i
                            drawLine(
                                color = boardColors.cellDivider,
                                start = Offset(x, 0f),
                                end = Offset(x, height),
                                strokeWidth = thinStroke
                            )
                            drawLine(
                                color = boardColors.cellDivider,
                                start = Offset(0f, y),
                                end = Offset(width, y),
                                strokeWidth = thinStroke
                            )
                        }
                    }

                    for (i in listOf(3, 6)) {
                        val x = cellW * i
                        val y = cellH * i
                        drawLine(
                            color = boardColors.boxDivider,
                            start = Offset(x, 0f),
                            end = Offset(x, height),
                            strokeWidth = boldStroke
                        )
                        drawLine(
                            color = boardColors.boxDivider,
                            start = Offset(0f, y),
                            end = Offset(width, y),
                            strokeWidth = boldStroke
                        )
                    }

                    // Crisp outer border aligned inside bounds.
                    val half = outerStroke / 2f
                    drawLine(boardColors.outerBorder, Offset(0f, half), Offset(width, half), outerStroke)
                    drawLine(boardColors.outerBorder, Offset(0f, height - half), Offset(width, height - half), outerStroke)
                    drawLine(boardColors.outerBorder, Offset(half, 0f), Offset(half, height), outerStroke)
                    drawLine(boardColors.outerBorder, Offset(width - half, 0f), Offset(width - half, height), outerStroke)
                }
        ) {
            val cellSizeDp = maxWidth / 9f
            val digitFontSp = (cellSizeDp.value * 0.56f).coerceIn(16f, 30f).sp
            val noteFontSp = (cellSizeDp.value * 0.24f).coerceIn(7.5f, 13f).sp

            Column(modifier = Modifier.fillMaxSize()) {
                for (row in 0 until 9) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        for (col in 0 until 9) {
                            val idx = row * 9 + col
                            val cell = cells[idx]
                            val isSelected = idx == selectedIndex
                            val isConflict = idx in conflictIndices
                            val isSameValue = selectedValue != null &&
                                cell.value == selectedValue &&
                                !isSelected
                            val isPeer = selectedCell != null &&
                                !isSelected &&
                                SudokuGenerator.isPeer(selectedCell, cell)

                            val targetBg = when {
                                isSelected -> boardColors.selectedCell
                                isConflict -> boardColors.conflictBackground
                                isSameValue -> boardColors.sameValueHighlight
                                cell.isHinted -> boardColors.hintBackground
                                isPeer -> boardColors.peerHighlight
                                else -> Color.Transparent
                            }
                            val animatedBg by animateColorAsState(
                                targetValue = targetBg,
                                animationSpec = tween(durationMillis = 120),
                                label = "cell_bg_$idx"
                            )

                            val digitColor = when {
                                isConflict && !cell.isGiven -> boardColors.conflictText
                                cell.isGiven -> boardColors.givenText
                                else -> boardColors.userText
                            }

                            val cellDesc = if (cell.value == 0) {
                                stringResource(R.string.cd_cell_empty, row + 1, col + 1)
                            } else {
                                stringResource(R.string.cd_cell_filled, row + 1, col + 1, cell.value)
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .background(animatedBg)
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(
                                                width = 2.dp,
                                                color = boardColors.selectedRing
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable { onCellClick(idx) }
                                    .semantics { contentDescription = cellDesc }
                                    .testTag("cell_${row}_${col}"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (cell.value != 0) {
                                    Text(
                                        text = cell.value.toString(),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = if (cell.isGiven) FontWeight.Bold else FontWeight.SemiBold,
                                        fontSize = digitFontSp,
                                        color = digitColor,
                                        textAlign = TextAlign.Center
                                    )
                                } else if (cell.notes.isNotEmpty()) {
                                    NotesMiniGrid(
                                        notes = cell.notes,
                                        highlightedDigit = selectedValue,
                                        noteColor = boardColors.notesText,
                                        highlightColor = boardColors.userText,
                                        fontSizeSp = noteFontSp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesMiniGrid(
    notes: Set<Int>,
    highlightedDigit: Int?,
    noteColor: Color,
    highlightColor: Color,
    fontSizeSp: androidx.compose.ui.unit.TextUnit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(2.dp)
    ) {
        for (r in 0 until 3) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                for (c in 0 until 3) {
                    val digit = r * 3 + c + 1
                    val isPresent = digit in notes
                    val isMatched = isPresent && highlightedDigit == digit
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isPresent) {
                            Text(
                                text = digit.toString(),
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = if (isMatched) FontWeight.Bold else FontWeight.Medium,
                                fontSize = fontSizeSp,
                                lineHeight = fontSizeSp,
                                color = if (isMatched) highlightColor else noteColor,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}
