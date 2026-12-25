package io.github.nanamochi.gsdem.simulation.state

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.dem.message.types.Delta
import io.github.nanamochi.gsdem.dem.message.types.DeltaSchema

/** Camera position, angles and field of view at one moment. */
data class Camera(
    val origin: Vector3,
    val angles: Vector3,
    val aim: Vector3,
    val fov: Float,
)

/** State shown by the recording client at one moment. */
data class ClientState(
    val map: String?,
    val camera: Camera,
    val viewEntity: Int,
    val lightStyles: Map<Int, ByteArray>,
    val entities: List<EntityState>,
    val players: List<PlayerInfo>,
)

/** Player slot data from userinfo or legacy updates. */
data class PlayerInfo(
    val slot: Int,
    val userId: Long,
    val name: String,
    val bot: Boolean,
    val frags: Int = 0,
)

/** Decoded fields of one entity. */
data class EntityState(
    val number: Int,
    val custom: Boolean,
    val schema: DeltaSchema,
    val fields: Delta,
)
