package com.example.sudoku.engine

import kotlin.random.Random

/**
 * Fast, guaranteed-unique Sudoku puzzle generator and bitmask MRV solver.
 */
object SudokuGenerator {

    private const val FULL_MASK = 0b1111111110 // bits 1..9

    fun generate(difficulty: Difficulty, random: Random = Random.Default): GeneratedPuzzle {
        val solution = generateSolvedGrid(random)
        val targetClues = random.nextInt(
            from = difficulty.targetCluesRange.first,
            until = difficulty.targetCluesRange.last + 1
        )
        val puzzle = carveCluesWithUniqueSolution(
            solution = solution,
            targetClues = targetClues,
            random = random
        )
        return GeneratedPuzzle(
            difficulty = difficulty,
            puzzle = puzzle,
            solution = solution
        )
    }

    fun generateSolvedGrid(random: Random = Random.Default): IntArray {
        val grid = IntArray(81)
        val rowMask = IntArray(9)
        val colMask = IntArray(9)
        val boxMask = IntArray(9)

        // Seed the three independent diagonal 3x3 boxes for fast randomized diversity.
        for (band in 0 until 3) {
            val digits = (1..9).toMutableList().apply { shuffle(random) }
            var idx = 0
            val startRow = band * 3
            val startCol = band * 3
            for (r in startRow until startRow + 3) {
                for (c in startCol until startCol + 3) {
                    val d = digits[idx++]
                    val bit = 1 shl d
                    grid[r * 9 + c] = d
                    rowMask[r] = rowMask[r] or bit
                    colMask[c] = colMask[c] or bit
                    boxMask[boxIndex(r, c)] = boxMask[boxIndex(r, c)] or bit
                }
            }
        }

        fillRemaining(grid, rowMask, colMask, boxMask, random)
        return grid
    }

    private fun fillRemaining(
        grid: IntArray,
        rowMask: IntArray,
        colMask: IntArray,
        boxMask: IntArray,
        random: Random
    ): Boolean {
        var bestCell = -1
        var bestCandidates = 0
        var minCount = 10

        for (i in 0 until 81) {
            if (grid[i] != 0) continue
            val r = i / 9
            val c = i % 9
            val b = boxIndex(r, c)
            val available = FULL_MASK and (rowMask[r] or colMask[c] or boxMask[b]).inv()
            val count = Integer.bitCount(available)
            if (count == 0) return false
            if (count < minCount) {
                minCount = count
                bestCell = i
                bestCandidates = available
                if (count == 1) break
            }
        }

        if (bestCell == -1) return true

        val r = bestCell / 9
        val c = bestCell % 9
        val b = boxIndex(r, c)
        val candidates = extractDigits(bestCandidates).apply { shuffle(random) }

        for (d in candidates) {
            val bit = 1 shl d
            grid[bestCell] = d
            rowMask[r] = rowMask[r] or bit
            colMask[c] = colMask[c] or bit
            boxMask[b] = boxMask[b] or bit

            if (fillRemaining(grid, rowMask, colMask, boxMask, random)) {
                return true
            }

            grid[bestCell] = 0
            rowMask[r] = rowMask[r] xor bit
            colMask[c] = colMask[c] xor bit
            boxMask[b] = boxMask[b] xor bit
        }
        return false
    }

    private fun carveCluesWithUniqueSolution(
        solution: IntArray,
        targetClues: Int,
        random: Random
    ): IntArray {
        val puzzle = solution.copyOf()
        var cluesRemaining = 81

        // Use rotational symmetry pairs first for aesthetic balance, then single cells for Hard puzzles.
        val pairPositions = (0..40).toMutableList().apply { shuffle(random) }
        for (pos in pairPositions) {
            if (cluesRemaining <= targetClues) break
            val mirror = 80 - pos
            val savedA = puzzle[pos]
            val savedB = puzzle[mirror]
            if (savedA == 0) continue

            val toRemove = if (pos == mirror) 1 else 2
            if (cluesRemaining - toRemove < targetClues) continue

            puzzle[pos] = 0
            puzzle[mirror] = 0

            if (countSolutions(puzzle, limit = 2) == 1) {
                cluesRemaining -= toRemove
            } else {
                puzzle[pos] = savedA
                puzzle[mirror] = savedB
            }
        }

        // Single-cell pass to hit precise clue targets on Medium & Hard boards.
        if (cluesRemaining > targetClues) {
            val remainingFilled = (0 until 81).filter { puzzle[it] != 0 }.toMutableList()
            remainingFilled.shuffle(random)
            for (pos in remainingFilled) {
                if (cluesRemaining <= targetClues) break
                val saved = puzzle[pos]
                puzzle[pos] = 0
                if (countSolutions(puzzle, limit = 2) == 1) {
                    cluesRemaining--
                } else {
                    puzzle[pos] = saved
                }
            }
        }

        return puzzle
    }

    /**
     * Counts solutions up to [limit] using Minimum Remaining Values (MRV) bitmask backtracking.
     */
    fun countSolutions(board: IntArray, limit: Int = 2): Int {
        val grid = board.copyOf()
        val rowMask = IntArray(9)
        val colMask = IntArray(9)
        val boxMask = IntArray(9)

        for (i in 0 until 81) {
            val d = grid[i]
            if (d == 0) continue
            val r = i / 9
            val c = i % 9
            val b = boxIndex(r, c)
            val bit = 1 shl d
            if ((rowMask[r] and bit) != 0 || (colMask[c] and bit) != 0 || (boxMask[b] and bit) != 0) {
                return 0
            }
            rowMask[r] = rowMask[r] or bit
            colMask[c] = colMask[c] or bit
            boxMask[b] = boxMask[b] or bit
        }

        var solutions = 0

        fun search() {
            if (solutions >= limit) return

            var bestCell = -1
            var bestCandidates = 0
            var minCount = 10

            for (i in 0 until 81) {
                if (grid[i] != 0) continue
                val r = i / 9
                val c = i % 9
                val b = boxIndex(r, c)
                val available = FULL_MASK and (rowMask[r] or colMask[c] or boxMask[b]).inv()
                val count = Integer.bitCount(available)
                if (count == 0) return
                if (count < minCount) {
                    minCount = count
                    bestCell = i
                    bestCandidates = available
                    if (count == 1) break
                }
            }

            if (bestCell == -1) {
                solutions++
                return
            }

            val r = bestCell / 9
            val c = bestCell % 9
            val b = boxIndex(r, c)

            var mask = bestCandidates
            while (mask != 0 && solutions < limit) {
                val bit = mask and -mask
                val digit = Integer.numberOfTrailingZeros(bit)
                mask = mask xor bit

                grid[bestCell] = digit
                rowMask[r] = rowMask[r] or bit
                colMask[c] = colMask[c] or bit
                boxMask[b] = boxMask[b] or bit

                search()

                grid[bestCell] = 0
                rowMask[r] = rowMask[r] xor bit
                colMask[c] = colMask[c] xor bit
                boxMask[b] = boxMask[b] xor bit
            }
        }

        search()
        return solutions
    }

    fun isValidCompleteGrid(grid: IntArray): Boolean {
        if (grid.size != 81) return false
        val rowMask = IntArray(9)
        val colMask = IntArray(9)
        val boxMask = IntArray(9)
        for (i in 0 until 81) {
            val d = grid[i]
            if (d !in 1..9) return false
            val r = i / 9
            val c = i % 9
            val b = boxIndex(r, c)
            val bit = 1 shl d
            if ((rowMask[r] and bit) != 0 || (colMask[c] and bit) != 0 || (boxMask[b] and bit) != 0) {
                return false
            }
            rowMask[r] = rowMask[r] or bit
            colMask[c] = colMask[c] or bit
            boxMask[b] = boxMask[b] or bit
        }
        return true
    }

    /**
     * Returns indices of cells that either conflict with a peer digit or contradict the unique solution.
     */
    fun findConflictIndices(cells: List<SudokuCell>): Set<Int> {
        val conflicts = mutableSetOf<Int>()
        for (i in cells.indices) {
            val cell = cells[i]
            if (cell.value == 0) continue
            if (cell.isWrong) {
                conflicts.add(i)
            }
            for (j in i + 1 until cells.size) {
                val other = cells[j]
                if (other.value == cell.value && isPeer(cell, other)) {
                    conflicts.add(i)
                    conflicts.add(j)
                }
            }
        }
        return conflicts
    }

    fun isPeer(a: SudokuCell, b: SudokuCell): Boolean {
        if (a.index == b.index) return false
        return a.row == b.row || a.col == b.col || a.box == b.box
    }

    private fun boxIndex(row: Int, col: Int): Int = (row / 3) * 3 + (col / 3)

    private fun extractDigits(mask: Int): MutableList<Int> {
        val list = mutableListOf<Int>()
        var m = mask
        while (m != 0) {
            val bit = m and -m
            list.add(Integer.numberOfTrailingZeros(bit))
            m = m xor bit
        }
        return list
    }
}
