package com.enaclee.enaverse.core;
import com.enaclee.enaverse.BuildConfig;
/** Actual installed artifact identity. No claim of a registered model artifact before L04/L06. */
public final class BuildIdentity {
    private BuildIdentity(){}
    public static String report(){
        return "ENAVERSE "+BuildConfig.VERSION_NAME+" ("+BuildConfig.VERSION_CODE+") · "+BuildConfig.BUILD_TYPE
            +"\nПакет: "+BuildConfig.APPLICATION_ID+"\nИсходный коммит: "+BuildConfig.SOURCE_SHA
            +"\nСхемы: рынок v7 · наблюдения v1 · события сценариев v2 · когорта v2 · доказательства v1 · snapshot v4"
            +"\nМодели: legacy Forecast (unversioned), cscalp-knn-v1-own/peer, flow-v1"
            +"\nПризнаки: "+FeatureFrame.VERSION+" (research/descriptive) · проверенных артефактов моделей пока нет.";
    }
}
