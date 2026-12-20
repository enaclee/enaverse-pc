package com.enaclee.enaverse.data;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.LifecycleQualification;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** One transition per research poll. No selection, rollback, or production-model mutation. */
public final class AutomaticQualification {
    private AutomaticQualification() {}

    static boolean due(long end,long grace,long now){
        return end>0 && grace>=0 && now>=end && now-end>=grace;
    }
    private static void requireGrant(BooleanSupplier enabled) {
        if(Thread.currentThread().isInterrupted()||!enabled.getAsBoolean())throw new CancellationException();
    }

    /** Observation after opt-out is allowed only for a separately registered manual study. */
    public static boolean automatic(ModelLifecycle life,ModelLifecycle.Plan p) {
        synchronized(life){
            try(Cursor c=life.getReadableDatabase().rawQuery(
                    "SELECT 1 FROM retrain_requests r JOIN events e ON e.id=r.id "+
                    "WHERE r.candidate=? AND e.kind='AUTO_ADAPTIVE_REQUEST' LIMIT 1",new String[]{p.candidate})){
                return c.moveToFirst();
            }
        }
    }

    /** Called only by the opt-in worker. Check the original automatic request binding before
     * moving a specific candidate. Other builds and manually requested studies are left alone. */
    static String advance(ModelLifecycle life,Store store,String market,BooleanSupplier enabled)throws Exception{
        synchronized(life){
            requireGrant(enabled);
            long now=System.currentTimeMillis();
            ModelLifecycle.Plan plan=life.plan();
            if(plan!=null&&plan.market.equals(market)&&due(plan.end,ModelLifecycle.GRACE,now)
                    &&life.automaticCandidate(plan.candidate)){
                requireGrant(enabled);
                life.seal(store);
                return "Теневая проверка завершена. Рабочая модель сохранена.";
            }
            SQLiteDatabase db=life.getReadableDatabase();
            String sql="SELECT c.id,c.horizon,c.state,q.end FROM candidates c "+
                    "JOIN qualifications q ON q.candidate=c.id "+
                    "WHERE c.market=? AND c.build=? AND c.state IN ('OOS_PENDING','OOS_RESEARCH_ELIGIBLE') "+
                    "AND c.id IN (SELECT r.candidate FROM retrain_requests r JOIN events e ON e.id=r.id "+
                    "WHERE r.market=? AND r.state='COMPLETED' AND e.kind='AUTO_ADAPTIVE_REQUEST') "+
                    "ORDER BY CASE c.state WHEN 'OOS_PENDING' THEN 0 ELSE 1 END,c.created,c.id";
            String id=null;int horizon=0;boolean pending=false;
            try(Cursor c=db.rawQuery(sql,new String[]{market,BuildConfig.SOURCE_SHA,market})){
                while(c.moveToNext()){
                    boolean check="OOS_PENDING".equals(c.getString(2));
                    if(check?!due(c.getLong(3),LifecycleQualification.GRACE,now):plan!=null)continue;
                    if(!life.automaticCandidate(c.getString(0)))continue;
                    id=c.getString(0);horizon=c.getInt(1);pending=check;break;
                }
            }
            if(id==null)return null;
            requireGrant(enabled);
            if(pending){
                life.qualify(store,market,horizon,id);
                return "Проверка на отдельном периоде завершена · +"+horizon+" мин";
            }
            life.register(market,horizon,id);
            return "Назначена теневая проверка · +"+horizon+" мин";
        }
    }
}
