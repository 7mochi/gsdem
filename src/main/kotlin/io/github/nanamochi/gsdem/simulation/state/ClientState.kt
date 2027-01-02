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
    val spectatorEntities: Set<Int>,
    val status: Status,
    val chat: List<ChatMessage>,
    val kills: List<KillNotice>,
    val events: List<GameEvent>,
    val scoreRows: List<ScoreRow>,
    val scoreboard: ScoreboardState,
    val textMessages: TextMessages,
    val agHud: AgHud,
    val viewModelAnimation: ViewModelAnimation? = null,
)

/** Player slot metadata from userinfo, game messages or legacy updates. */
data class PlayerInfo(
    val slot: Int,
    val userId: Long,
    val name: String,
    val bot: Boolean,
    val frags: Int = 0,
    val deaths: Int = 0,
    val team: String? = null,
    val teamNumber: Int = 0,
    val model: String? = null,
    val topColor: Int? = null,
    val bottomColor: Int? = null,
    val steamId: Long? = null,
    val hltv: Boolean = false,
)

/** HUD values for the recorded player. */
data class Status(
    val health: Int = 0,
    val armor: Int = 0,
    val weapons: Long = 0,
    val weaponId: Int = 0,
    val viewModel: Int = 0,
    val ammo: Ammo = Ammo(),
    val weapon: String? = null,
    val clip: Int? = null,
    val ammoByType: Map<Int, Int> = emptyMap(),
    val weaponList: Map<Int, WeaponListEntry> = emptyMap(),
)

/** One weapon's entry from the `WeaponList` user message. */
data class WeaponListEntry(
    val name: String,
    val ammoType: Int,
    val ammo2Type: Int,
    val maxAmmo: Int,
    val maxAmmo2: Int,
    val slot: Int,
    val position: Int,
    val flags: Int,
)

/** Carried ammo counts from clientdata. */
data class Ammo(
    val shells: Int = 0,
    val bullets: Int = 0,
    val cells: Int = 0,
    val rockets: Int = 0,
)

/** Decoded fields of one entity. */
data class EntityState(
    val number: Int,
    val custom: Boolean,
    val schema: DeltaSchema,
    val fields: Delta,
) {
    internal fun floatField(name: String): Float =
        fields.value(schema, name)?.asF64()?.toFloat() ?: 0f

    internal fun intField(name: String): Int = fields.value(schema, name)?.asI64()?.toInt() ?: 0

    internal fun origin(): Vector3 =
        Vector3(floatField("origin[0]"), floatField("origin[1]"), floatField("origin[2]"))

    internal fun angles(): Vector3 =
        Vector3(floatField("angles[0]"), floatField("angles[1]"), floatField("angles[2]"))
}

/** Animation playing on the first-person weapon. */
data class ViewModelAnimation(val sequence: Int, val body: Int, val startedAt: Double)
