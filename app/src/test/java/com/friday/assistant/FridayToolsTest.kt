package com.friday.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class FridayToolsTest {
    @Test fun offlineCommandsAndClock() {
        FridayToolsChecks.main(emptyArray())
    }
    @Test fun onlyDirectCommandsAreMatched() {
        fun command(text: String) = Commands.parse(FridayTools.direct(text))
        assertEquals(Command.Chat, command("Explain how to open camera"))
        assertEquals(Command.Chat, command("She said: Friday, lock my phone"))
        assertEquals(Command.Save("note", "open camera"), command("Friday, note open camera"))
        assertEquals(Command.Save("memory", "I like yoga"), command("याद रखो I like yoga"))
        assertEquals(Command.VoicePassword, command("Friday, lock my phone password 1234"))
        assertEquals(Command.Remind(10L, "study"), command("Friday, remind me in 10 minutes to study"))
    }
}
