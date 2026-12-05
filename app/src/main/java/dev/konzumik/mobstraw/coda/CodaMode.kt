package dev.konzumik.mobstraw.coda

/** coda's display modes, in the order its keys 1–4 had them. */
enum class CodaMode(val title: String) {
    Bars("ПОЛОСЫ"),
    Mirror("ЗЕРКАЛО"),
    Mountains("ГОРЫ"),
    Ring("КОЛЬЦО"),
}

/** What the little analyzer in the player draws; tapping it goes to the next one. Кольцо doesn't fit in a strip. */
enum class MiniViz(val title: String, val mode: CodaMode?) {
    Strawberry("Strawberry", null),
    Bars("Полосы", CodaMode.Bars),
    Mirror("Зеркало", CodaMode.Mirror),
    Mountains("Горы", CodaMode.Mountains),
}
