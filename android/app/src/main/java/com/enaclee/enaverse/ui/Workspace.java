package com.enaclee.enaverse.ui;
/** Display selection is independent of model horizon and data source. */
public enum Workspace{
    MARKET("Рынок"),SCALP("CScalp"),RESEARCH("Исследования"),HISTORY("История"),ASSISTANT("Ассистент"),SETTINGS("Настройки");
    public final String label;Workspace(String s){label=s;}
    public boolean chart(){return this==MARKET||this==SCALP;}
    public static Workspace restore(String name){try{return valueOf(name);}catch(RuntimeException e){return MARKET;}}
}
