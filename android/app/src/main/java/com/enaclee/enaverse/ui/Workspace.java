package com.enaclee.enaverse.ui;
/** Display selection is independent of model horizon and data source. */
public enum Workspace{
    MARKET("Рынок"),CHARTS("Графики"),EXPORT("Экспорт"),SCALP("CScalp"),RESEARCH("Исследования"),HISTORY("История");
    public final String label;Workspace(String s){label=s;}
    public boolean chart(){return this==MARKET||this==CHARTS||this==SCALP;}
    public static Workspace restore(String name){try{Workspace w=valueOf(name);return w==SCALP?MARKET:w==RESEARCH||w==HISTORY?EXPORT:w;}catch(RuntimeException e){return MARKET;}}
}
