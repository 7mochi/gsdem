package io.github.nanamochi.gsdem.dem.message.types

/** Resource type announced in `svc_resourcelist`. */
enum class ResourceType(val id: Int) {
    Sound(0),
    Skin(1),
    Model(2),
    Decal(3),
    Generic(4),
    EventScript(5),
    World(6);

    companion object {
        private val byId: Map<Int, ResourceType> = entries.associateBy(ResourceType::id)

        fun from(id: Int): ResourceType =
            byId[id] ?: throw IllegalArgumentException("Unknown ResourceType id: $id")
    }
}
