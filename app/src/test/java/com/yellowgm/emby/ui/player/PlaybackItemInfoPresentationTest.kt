package com.yellowgm.emby.ui.player

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.PersonInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackItemInfoPresentationTest {
    @Test
    fun episodePopupUsesSeriesNameAndEpisodeNumber() {
        val item = EmbyItem(
            id = "episode-1",
            name = "第01集",
            type = "Episode",
            seriesName = "吞噬星空",
            parentIndexNumber = 1,
            indexNumber = 1,
        )

        assertEquals("吞噬星空", playbackInfoTitle(item))
        assertEquals("S1:E1 · 第01集", playbackInfoEpisodeLabel(item))
    }

    @Test
    fun popupDateUsesPremiereDateWithoutTime() {
        val item = EmbyItem(id = "episode-1", premiereDate = "2020-11-29T00:00:00Z")

        assertEquals("2020/11/29", playbackInfoDate(item))
        assertNull(playbackInfoDate(EmbyItem(id = "episode-2")))
    }

    @Test
    fun popupShowsActorsFirstAndRemovesDuplicatePeople() {
        val actor = PersonInfo(id = "person-1", name = "演员甲", type = "Actor")
        val item = EmbyItem(
            id = "episode-1",
            people = listOf(
                PersonInfo(id = "director-1", name = "导演乙", type = "Director"),
                actor,
                actor.copy(),
            ),
        )

        assertEquals(listOf(actor), playbackInfoActors(item))
    }

    @Test
    fun popupFallsBackToAllPeopleWhenServerOmitsActorType() {
        val person = PersonInfo(id = "person-1", name = "演员甲")
        assertEquals(listOf(person), playbackInfoActors(EmbyItem(id = "episode-1", people = listOf(person))))
    }
}
