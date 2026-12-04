package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class ChampionChallengerTest{
    @Test public void revisionAndProductionFailClosed(){
        assertTrue(ChampionChallenger.revisionMatches(0,0));assertFalse(ChampionChallenger.revisionMatches(2,1));assertFalse(ChampionChallenger.revisionMatches(-1,-1));assertFalse(ChampionChallenger.productionAllowed());
    }
}
