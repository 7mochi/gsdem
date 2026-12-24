package io.github.nanamochi.gsdem.dem.demo.types

/** Type byte values of demo protocol 4 frames. */
enum class LegacyFrameType(val id: Int) {
    NetworkStart(0),
    Network(1),
    DemoStart(2),
    NetworkSequence(3),
    EmptyRecord(4),
    ConsoleCommand(5),
    RefParams(6),
    Buffer(7),
    NextSection(8);

    companion object {
        private val byId: Map<Int, LegacyFrameType> = entries.associateBy(LegacyFrameType::id)

        fun from(id: Int): LegacyFrameType? = byId[id]
    }
}
