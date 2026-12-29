package uk.me.phi.weartok.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedServiceTest {
    @Test fun recoverOnceFromASettledEmptyPage() {
        assertEquals(FeedStep.WAIT,emptyFeedStep("blank",1,false))
        assertEquals(FeedStep.ADVANCE,emptyFeedStep("cards",2,false))
        assertEquals(FeedStep.RELOAD,emptyFeedStep("blank",7,false))
        assertEquals(FeedStep.WAIT,emptyFeedStep("blank",7,true))
        assertEquals(FeedStep.ADVANCE,emptyFeedStep("cards",8,true))
    }

    @Test fun slowPagesAndAccountPromptsAreNotReloaded() {
        assertEquals(FeedStep.WAIT,emptyFeedStep("loading",9,false))
        assertEquals(FeedStep.WAIT,emptyFeedStep(null,9,false))
        assertEquals(FeedStep.VERIFY,emptyFeedStep("verify",9,false))
        assertEquals(FeedStep.SIGN_IN,emptyFeedStep("login",9,false))
    }
}
