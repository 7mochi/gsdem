package io.github.nanamochi.gsdem.simulation

import com.badlogic.gdx.math.Vector3
import io.github.nanamochi.gsdem.simulation.state.BeamEffect
import io.github.nanamochi.gsdem.simulation.state.Camera
import io.github.nanamochi.gsdem.simulation.state.DecalEffect
import io.github.nanamochi.gsdem.simulation.state.DotEffect
import io.github.nanamochi.gsdem.simulation.state.DynamicLight
import io.github.nanamochi.gsdem.simulation.state.EntityState
import io.github.nanamochi.gsdem.simulation.state.Gait
import io.github.nanamochi.gsdem.simulation.state.ModelEffect
import io.github.nanamochi.gsdem.simulation.state.PlayerInfo
import io.github.nanamochi.gsdem.simulation.state.SequenceChange
import io.github.nanamochi.gsdem.simulation.state.SpriteEffect
import io.github.nanamochi.gsdem.simulation.state.Status
import io.github.nanamochi.gsdem.simulation.state.StreakEffect
import io.github.nanamochi.gsdem.simulation.state.TrailEffect
import io.github.nanamochi.gsdem.simulation.state.ViewModelAnimation

/** Entity transform, gait and sequence change. */
data class PresentedEntity(
    val entity: EntityState,
    val origin: Vector3,
    val angles: Vector3,
    val gait: Gait?,
    val change: SequenceChange? = null,
)

/** Camera, entities, players and HUD state for drawing. */
data class PresentedScene(
    val camera: Camera,
    val time: Double,
    val clientTime: Float,
    val viewEntity: Int,
    val entities: List<PresentedEntity>,
    val players: List<PlayerInfo>,
    val status: Status,
    val viewModelAnimation: ViewModelAnimation?,
    val modelNames: Map<Int, String>,
    val sprites: List<SpriteEffect> = emptyList(),
    val dots: List<DotEffect> = emptyList(),
    val beams: List<BeamEffect> = emptyList(),
    val trails: List<TrailEffect> = emptyList(),
    val streaks: List<StreakEffect> = emptyList(),
    val modelEffects: List<ModelEffect> = emptyList(),
    val lights: List<DynamicLight> = emptyList(),
    val decals: List<DecalEffect> = emptyList(),
    val decalRevision: Long = 0L,
    val povEntity: Int? = null,
    val viewModelPath: String? = null,
)
