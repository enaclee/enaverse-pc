package com.enaclee.enaverse.data;

import com.enaclee.enaverse.data.BybitFeed.HttpError;
import com.enaclee.enaverse.data.BybitFeed.RestPause;
import org.junit.Test;

/** Offline tests with an explicit elapsed-time clock. No live quotes or network requests. */
public final class BybitRestPauseTest {
    private static void require(boolean value,String message){
        if(!value)throw new AssertionError(message);
    }

    private static HttpError rejection(int code){
        try{HttpError.checkRetCode(code,"");}
        catch(HttpError error){return error;}
        throw new AssertionError("Expected Bybit rejection "+code);
    }

    private static void expectPaused(RestPause pause,long now,String message){
        try{pause.check(now);}
        catch(HttpError error){
            require(message.equals(error.getMessage()),"Wrong reason: "+error.getMessage());
            return;
        }
        throw new AssertionError("Unexpected admission at "+now);
    }

    @Test public void httpRefusalsKeepTheirOriginalStatus()throws Exception{
        for(int status:new int[]{403,429,451}){
            RestPause pause=new RestPause();
            HttpError error=new HttpError(status);
            require(error.progressCode().equals("HTTP_"+status),"Wrong HTTP event");
            pause.record(error,20);
            expectPaused(pause,21,"HTTP "+status);
            expectPaused(pause,900019,"HTTP "+status);
            pause.check(900020);
        }
    }

    @Test public void bybitRestrictionsPauseBothWorkersForFifteenMinutes()throws Exception{
        for(int code:new int[]{10006,10009,10024}){
            RestPause pause=new RestPause();
            HttpError error=rejection(code);
            require(error.progressCode().equals("RETCODE_"+code),"HTTP and retCode confused");
            pause.record(error,100);
            require(pause.active(100),"Repair worker is not paused");
            expectPaused(pause,100,"retCode "+code);
            expectPaused(pause,900099,"retCode "+code);
            pause.check(900100);
            require(!pause.active(900100),"A local denial extended the pause");
        }
    }

    @Test public void repairRefusalBetweenCyclesResumesAtTheDeadline(){
        for(HttpError error:new HttpError[]{new HttpError(403),new HttpError(429),new HttpError(451),
                rejection(10006),rejection(10009),rejection(10024)}){
            RestPause pause=new RestPause();
            int[] calls={0};
            Runnable work=()->calls[0]++;
            long next=pause.runWhenReady(0,work);
            require(next==900000&&calls[0]==1,"Unexpected first cycle");
            pause.record(error,60000);
            next+=pause.runWhenReady(next,work);
            require(calls[0]==1&&next==960000,"Blocked cycle skipped the expiry");
            require(pause.runWhenReady(next,work)==900000&&calls[0]==2,"Cycle did not resume");
        }
    }

    @Test public void anotherRefusalWhileWaitingMovesTheWakeup(){
        RestPause pause=new RestPause();
        pause.record(new HttpError(403),60000);
        Runnable blocked=()->{throw new AssertionError("Premature network work");};
        require(pause.runWhenReady(900000,blocked)==60000,"Wrong initial delay");
        pause.record(rejection(10006),905000);
        require(pause.runWhenReady(960000,blocked)==845000,"New deadline ignored");
    }

    @Test public void otherFailuresDoNotStopTheRestCycle()throws Exception{
        RestPause pause=new RestPause();
        HttpError.checkRetCode(0,"OK");
        for(int status:new int[]{400,404,500,503})pause.record(new HttpError(status),50);
        for(int code:new int[]{10001,10010,10016,10029}){
            try{
                HttpError.checkRetCode(code,"detail");
                throw new AssertionError("Failure ignored "+code);
            }catch(IllegalStateException expected){
                require(expected.getMessage().equals("retCode "+code+" detail"),"Diagnostic lost");
            }
        }
        pause.check(51);
    }

    @Test public void concurrentRefusalsCannotShortenPauseOrMaskFirstReason()throws Exception{
        RestPause pause=new RestPause();
        pause.record(rejection(10009),200);
        pause.record(new HttpError(429),300);
        pause.record(new HttpError(403),220);
        expectPaused(pause,900299,"retCode 10009");
        pause.check(900300);
        pause.record(new HttpError(403),900301);
        expectPaused(pause,900302,"HTTP 403");
    }
}
