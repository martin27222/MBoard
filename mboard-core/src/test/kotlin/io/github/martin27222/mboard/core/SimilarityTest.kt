package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals

class SimilarityTest {
    @Test fun equalIgnoringCase() = assertEquals(0, Similarity.distance("kowalczyk", "Kowalczyk", 2))
    @Test fun missingLetter() = assertEquals(1, Similarity.distance("kowalcyk", "Kowalczyk", 2))
    @Test fun extraLetter() = assertEquals(1, Similarity.distance("halllo", "hallo", 2))
    @Test fun wrongLetter() = assertEquals(1, Similarity.distance("scjön", "schön", 2))
    @Test fun swappedNeighbours() = assertEquals(1, Similarity.distance("shcön", "schön", 2))
    @Test fun twoErrors() = assertEquals(2, Similarity.distance("kowlacyk", "Kowalczyk", 2))
    @Test fun beyondMaxIsCapped() = assertEquals(3, Similarity.distance("abcdefgh", "zyxwvuts", 2))
    @Test fun lengthGapIsCapped() = assertEquals(2, Similarity.distance("ab", "abcdef", 1))
    @Test fun emptyAgainstWord() = assertEquals(2, Similarity.distance("", "ab", 2))

    @Test fun maxDistanceGrowsWithLength() {
        assertEquals(listOf(-1, 1, 1, 2, 2, 3, 3, 4, 4), listOf(2, 3, 5, 6, 8, 9, 11, 12, 30).map { Similarity.maxDistanceFor(it, 3) })
        assertEquals(listOf(1, 1, 2), listOf(4, 9, 10).map { Similarity.maxDistanceFor(it, 5) })
    }
}
