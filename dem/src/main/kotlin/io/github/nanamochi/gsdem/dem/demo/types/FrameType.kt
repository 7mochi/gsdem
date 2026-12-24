package io.github.nanamochi.gsdem.dem.demo.types

/** Type byte values of demo protocol 5 frames. */
enum class FrameType(val id: Int) {
    NetworkStart(0),
    Network(1),
    DemoStart(2),
    ConsoleCommand(3),
    ClientData(4),
    NextSection(5),
    Event(6),
    WeaponAnim(7),
    Sound(8),
    DemoBuffer(9);

    companion object {
        private val byId: Map<Int, FrameType> = entries.associateBy(FrameType::id)

        fun from(id: Int): FrameType? = byId[id]
    }
}
