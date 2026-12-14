package com.enaclee.enaverse.ui;

/** Each workspace reuses the same views, live snapshot and per-market state. */
public enum ChartKind {
    PRICE("Свечи","Цена и оборот","Столбцы под свечой показывают исполненные покупки и продажи. Нажми на свечу для разбора."),
    FOOTPRINT("Footprint","Сделки по цене","Где и на какую сумму исполнялись сделки. Ячейки показывают наблюдавшийся оборот."),
    HEATMAP("Heatmap","Карта заявок","Заявки в стакане могут исчезнуть до исполнения. Раздвинь пальцы для увеличения."),
    IMPACT("Глубина","Проскальзывание L50","Цена прохода на 10 000 USDT относительно лучшей цены каждой стороны. Видимые заявки без учёта комиссии и задержки."),
    DELTA("Дельта","Дельта и CVD","Разница агрессивных покупок и продаж. Накопление начинается заново после разрыва."),
    PRESSURE("Поток","Давление и спред","Сопоставь сторону активных сделок, очередь заявок и стоимость пересечения спреда."),
    OI("Интерес","Открытый интерес","Объём открытых контрактов. Рост сам по себе не раскрывает направление позиций."),
    BASIS("Базис","Спот и фьючерс","Как расходятся цены одного актива. Сравнение требует синхронных котировок."),
    MOMENTUM("Импульс","Движение цены","Сравни скорость движения на разных отрезках. Разрывы в данных оставлены пустыми."),
    FORECAST("Ошибки","Проверка прогнозов","Меньшая ошибка лучше. База сравнения — та же цена через заданное время.");
    public final String label,title,hint;
    ChartKind(String label,String title,String hint){this.label=label;this.title=title;this.hint=hint;}
    public ChartKind next(int offset){ChartKind[] a=values();return a[Math.floorMod(ordinal()+offset,a.length)];}
    public static ChartKind restore(String name){
        try{return valueOf(name);}catch(RuntimeException invalid){return PRICE;}
    }
}
