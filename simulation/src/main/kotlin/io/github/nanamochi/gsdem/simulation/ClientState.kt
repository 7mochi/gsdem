package io.github.nanamochi.gsdem.simulation

import com.badlogic.gdx.math.Vector3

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
)
