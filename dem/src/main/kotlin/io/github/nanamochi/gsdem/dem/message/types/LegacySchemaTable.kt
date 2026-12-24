package io.github.nanamochi.gsdem.dem.message.types

/** Fixed struct schemas for demo protocol 4 network protocols 27, 35, 38, 39 and 40. */
object LegacySchemaTable {
    private val clientData: DeltaSchema by lazy { buildClientData() }
    private val weaponData: DeltaSchema by lazy { buildWeaponData() }
    private val entityStates: Map<Int, DeltaSchema> by lazy {
        (27..40).associateWith { buildEntity(it, custom = false, player = false) }
    }
    private val playerEntityStates: Map<Int, DeltaSchema> by lazy {
        (27..40).associateWith { buildEntity(it, custom = false, player = true) }
    }
    private val customEntityStates: Map<Int, DeltaSchema> by lazy {
        (27..40).associateWith { buildEntity(it, custom = true, player = false) }
    }

    /** Client data schema used by playback. */
    fun clientData(version: Int): DeltaSchema {
        requireVersion(version)

        return clientData
    }

    /** Weapon data schema used by playback. */
    fun weaponData(version: Int): DeltaSchema {
        requireVersion(version)

        return weaponData
    }

    /** Entity schema. [custom] selects the custom entity schema. */
    fun entity(version: Int, custom: Boolean): DeltaSchema {
        requireVersion(version)

        return if (custom) customEntityStates.getValue(version) else entityStates.getValue(version)
    }

    /** Player entity schema. */
    fun playerEntity(version: Int): DeltaSchema {
        requireVersion(version)

        return playerEntityStates.getValue(version)
    }

    /** Looks up a schema by name. */
    fun schema(version: Int, name: String): DeltaSchema? {
        requireVersion(version)

        return when (name) {
            "clientdata_t" -> clientData(version)
            "weapon_data_t" -> weaponData(version)
            "entity_state_t" -> entity(version, custom = false)
            "entity_state_player_t" -> playerEntity(version)
            "custom_entity_state_t" -> customEntity(version)
            else -> null
        }
    }

    /** Custom entity schema. */
    fun customEntity(version: Int): DeltaSchema {
        requireVersion(version)

        return customEntityStates.getValue(version)
    }

    private fun requireVersion(version: Int): Int {
        require(version in 27..40) { "unsupported legacy protocol version $version" }

        return version
    }

    private fun field(
        name: String,
        type: DeltaType,
        offset: Int,
        bits: Int,
        pre: Long = 4000,
        post: Long = 4000,
        signed: Boolean = false,
    ): DeltaField =
        DeltaField(
            name.encodeToByteArray(),
            if (signed) type + DeltaType.Signed else type,
            offset,
            1,
            bits,
            pre,
            post,
        )

    private fun buildClientData(): DeltaSchema =
        DeltaSchema(
            "clientdata_t".encodeToByteArray(),
            listOf(
                field("flTimeStepSound", DeltaType.Integer, 76, 10),
                field("origin[0]", DeltaType.Float, 0, 21, pre = 512000, signed = true),
                field("origin[1]", DeltaType.Float, 4, 21, pre = 512000, signed = true),
                field("velocity[0]", DeltaType.Float, 12, 16, signed = true),
                field("velocity[1]", DeltaType.Float, 16, 16, signed = true),
                field("m_flNextAttack", DeltaType.Float, 124, 22, pre = 4000000, signed = true),
                field("origin[2]", DeltaType.Float, 8, 21, pre = 512000, signed = true),
                field("velocity[2]", DeltaType.Float, 20, 16, signed = true),
                field("ammo_nails", DeltaType.Integer, 112, 10, signed = true),
                field("ammo_shells", DeltaType.Integer, 108, 10, signed = true),
                field("ammo_cells", DeltaType.Integer, 116, 10, signed = true),
                field("ammo_rockets", DeltaType.Integer, 120, 10, signed = true),
                field("m_iId", DeltaType.Integer, 104, 5),
                // Punch angles are signed 16-bit 360/65536 turns.
                // raw / 8192 * 45 equals raw * 360 / 65536.
                field(
                    "punchangle[2]",
                    DeltaType.Float,
                    36,
                    16,
                    pre = 32_768_000,
                    post = 180_000,
                    signed = true,
                ),
                field("flags", DeltaType.Integer, 40, 32),
                field("weaponanim", DeltaType.Integer, 100, 8),
                field("health", DeltaType.Float, 64, 10, signed = true),
                field("maxspeed", DeltaType.Float, 92, 16, pre = 40000),
                field("flDuckTime", DeltaType.Integer, 80, 10),
                field("view_ofs[2]", DeltaType.Float, 60, 10, signed = true),
                field(
                    "punchangle[0]",
                    DeltaType.Float,
                    28,
                    16,
                    pre = 32_768_000,
                    post = 180_000,
                    signed = true,
                ),
                field(
                    "punchangle[1]",
                    DeltaType.Float,
                    32,
                    16,
                    pre = 32_768_000,
                    post = 180_000,
                    signed = true,
                ),
                field("viewmodel", DeltaType.Integer, 24, 10),
                field("weapons", DeltaType.Integer, 72, 32),
                field("pushmsec", DeltaType.Integer, 132, 11),
                field("deadflag", DeltaType.Integer, 136, 3),
                field("fov", DeltaType.Float, 96, 8),
                field("physinfo", DeltaType.String, 140, 1),
                field("bInDuck", DeltaType.Integer, 68, 1),
                field("flSwimTime", DeltaType.Integer, 84, 10),
                field("waterjumptime", DeltaType.Integer, 88, 15),
                field("waterlevel", DeltaType.Integer, 44, 2),
                field("iuser1", DeltaType.Integer, 396, 2),
                field("iuser2", DeltaType.Integer, 400, 5),
            ),
        )

    private fun buildWeaponData(): DeltaSchema =
        DeltaSchema(
            "weapon_data_t".encodeToByteArray(),
            listOf(
                field("m_flTimeWeaponIdle", DeltaType.Float, 16, 22, pre = 4000000, signed = true),
                field(
                    "m_flNextPrimaryAttack",
                    DeltaType.Float,
                    8,
                    22,
                    pre = 4000000,
                    signed = true,
                ),
                field("m_flNextReload", DeltaType.Float, 28, 22, pre = 4000000, signed = true),
                field("m_fNextAimBonus", DeltaType.Float, 44, 22, pre = 4000000, signed = true),
                field(
                    "m_flNextSecondaryAttack",
                    DeltaType.Float,
                    12,
                    22,
                    pre = 4000000,
                    signed = true,
                ),
                field("m_iClip", DeltaType.Integer, 4, 10, signed = true),
                field("m_flPumpTime", DeltaType.Float, 32, 22, pre = 4000000, signed = true),
                field("m_fInSpecialReload", DeltaType.Integer, 24, 2),
                field("m_fReloadTime", DeltaType.Float, 36, 16, pre = 400000),
                field("m_fInReload", DeltaType.Integer, 20, 1),
                field("m_fAimedDamage", DeltaType.Float, 40, 6, pre = 400),
                field("m_fInZoom", DeltaType.Integer, 48, 1),
                field("m_iWeaponState", DeltaType.Integer, 52, 2),
                field("m_iId", DeltaType.Integer, 0, 5),
            ),
        )

    private fun buildEntity(version: Int, custom: Boolean, player: Boolean): DeltaSchema {
        val name =
            when {
                custom -> "custom_entity_state_t"
                player -> "entity_state_player_t"
                else -> "entity_state_t"
            }

        if (custom) {
            return DeltaSchema(name.encodeToByteArray(), customEntityFields())
        }

        return DeltaSchema(name.encodeToByteArray(), entityFields(version))
    }

    private fun entityFields(version: Int): List<DeltaField> {
        // Entity origins use the P38 16-bit 1/8 layout in every version.
        val originBits = 16
        val originPre = 32000L
        // P27 and P35 send frame as u16 / 256, P38 and later send u8 raw.
        val frameBits = if (version <= 35) 16 else 8
        val framePre = if (version <= 35) 1024000L else 4000L
        // P27 divides the signed framerate byte by 64, P35 and later divide by 16.
        val frameratePre = if (version <= 27) 256000L else 64000L
        val fields =
            linkedMapOf(
                "animtime" to field("animtime", DeltaType.TimeWindow8, 92, 8),
                "frame" to field("frame", DeltaType.Float, 48, frameBits, pre = framePre),
                "origin[0]" to
                    field(
                        "origin[0]",
                        DeltaType.Float,
                        16,
                        originBits,
                        pre = originPre,
                        signed = true,
                    ),
                "angles[0]" to field("angles[0]", DeltaType.Angle, 28, 16),
                "angles[1]" to field("angles[1]", DeltaType.Angle, 32, 16),
                "origin[1]" to
                    field(
                        "origin[1]",
                        DeltaType.Float,
                        20,
                        originBits,
                        pre = originPre,
                        signed = true,
                    ),
                "origin[2]" to
                    field(
                        "origin[2]",
                        DeltaType.Float,
                        24,
                        originBits,
                        pre = originPre,
                        signed = true,
                    ),
                "sequence" to field("sequence", DeltaType.Integer, 44, 8),
                "gaitsequence" to field("gaitsequence", DeltaType.Integer, 184, 8),
                "modelindex" to field("modelindex", DeltaType.Integer, 40, 10),
                "movetype" to field("movetype", DeltaType.Integer, 88, 4),
                "solid" to field("solid", DeltaType.Short, 58, 3),
                "mins[0]" to field("mins[0]", DeltaType.Float, 124, 16, pre = 32000, signed = true),
                "mins[1]" to field("mins[1]", DeltaType.Float, 128, 16, pre = 32000, signed = true),
                "mins[2]" to field("mins[2]", DeltaType.Float, 132, 16, pre = 32000, signed = true),
                "maxs[0]" to field("maxs[0]", DeltaType.Float, 136, 16, pre = 32000, signed = true),
                "maxs[1]" to field("maxs[1]", DeltaType.Float, 140, 16, pre = 32000, signed = true),
                "maxs[2]" to field("maxs[2]", DeltaType.Float, 144, 16, pre = 32000, signed = true),
                "endpos[0]" to field("endpos[0]", DeltaType.Float, 240, 13, signed = true),
                "endpos[1]" to field("endpos[1]", DeltaType.Float, 244, 13, signed = true),
                "endpos[2]" to field("endpos[2]", DeltaType.Float, 248, 13, signed = true),
                "startpos[0]" to field("startpos[0]", DeltaType.Float, 228, 13, signed = true),
                "startpos[1]" to field("startpos[1]", DeltaType.Float, 232, 13, signed = true),
                "startpos[2]" to field("startpos[2]", DeltaType.Float, 236, 13, signed = true),
                "impacttime" to field("impacttime", DeltaType.TimeWindowBig, 252, 13, pre = 400000),
                "starttime" to field("starttime", DeltaType.TimeWindowBig, 256, 13, pre = 400000),
                "weaponmodel" to field("weaponmodel", DeltaType.Integer, 180, 10),
                "owner" to field("owner", DeltaType.Integer, 152, 5),
                "effects" to field("effects", DeltaType.Integer, 60, 8),
                "eflags" to field("eflags", DeltaType.Integer, 68, 1),
                "angles[2]" to field("angles[2]", DeltaType.Angle, 36, 16),
                "colormap" to field("colormap", DeltaType.Integer, 52, 16),
                "framerate" to
                    field("framerate", DeltaType.Float, 96, 8, pre = frameratePre, signed = true),
                "skin" to field("skin", DeltaType.Short, 56, 9, signed = true),
                "controller[0]" to field("controller[0]", DeltaType.Byte, 104, 8),
                "controller[1]" to field("controller[1]", DeltaType.Byte, 105, 8),
                "controller[2]" to field("controller[2]", DeltaType.Byte, 106, 8),
                "controller[3]" to field("controller[3]", DeltaType.Byte, 107, 8),
                "blending[0]" to field("blending[0]", DeltaType.Byte, 108, 8),
                "blending[1]" to field("blending[1]", DeltaType.Byte, 109, 8),
                "body" to field("body", DeltaType.Integer, 100, 8),
                "rendermode" to field("rendermode", DeltaType.Integer, 72, 8),
                "renderamt" to field("renderamt", DeltaType.Integer, 76, 8),
                "renderfx" to field("renderfx", DeltaType.Integer, 84, 8),
                "scale" to field("scale", DeltaType.Float, 64, 16, pre = 1024000),
                "rendercolor.r" to field("rendercolor.r", DeltaType.Byte, 80, 8),
                "rendercolor.g" to field("rendercolor.g", DeltaType.Byte, 81, 8),
                "rendercolor.b" to field("rendercolor.b", DeltaType.Byte, 82, 8),
                "aiment" to field("aiment", DeltaType.Integer, 148, 11),
                "basevelocity[0]" to
                    field("basevelocity[0]", DeltaType.Float, 188, 16, pre = 32000, signed = true),
                "basevelocity[1]" to
                    field("basevelocity[1]", DeltaType.Float, 192, 16, pre = 32000, signed = true),
                "basevelocity[2]" to
                    field("basevelocity[2]", DeltaType.Float, 196, 16, pre = 32000, signed = true),
                "team" to field("team", DeltaType.Integer, 164, 4),
                "playerclass" to field("playerclass", DeltaType.Integer, 168, 4),
                "friction" to
                    field("friction", DeltaType.Float, 156, 16, pre = 32000, signed = true),
                "usehull" to field("usehull", DeltaType.Integer, 200, 1),
                "gravity" to
                    field("gravity", DeltaType.Float, 160, 16, pre = 128000, signed = true),
                "spectator" to field("spectator", DeltaType.Integer, 176, 1),
                "iuser1" to field("iuser1", DeltaType.Integer, 260, 32),
                "iuser2" to field("iuser2", DeltaType.Integer, 264, 32),
            )
        return fields.values.toList()
    }

    private fun customEntityFields(): List<DeltaField> =
        listOf(
            field("rendermode", DeltaType.Integer, 72, 8),
            field("origin[0]", DeltaType.Float, 16, 17, pre = 32000, signed = true),
            field("origin[1]", DeltaType.Float, 20, 17, pre = 32000, signed = true),
            field("origin[2]", DeltaType.Float, 24, 17, pre = 32000, signed = true),
            field("angles[0]", DeltaType.Float, 28, 17, pre = 32000, signed = true),
            field("angles[1]", DeltaType.Float, 32, 17, pre = 32000, signed = true),
            field("angles[2]", DeltaType.Float, 36, 17, pre = 32000, signed = true),
            field("sequence", DeltaType.Integer, 44, 16),
            field("skin", DeltaType.Integer, 56, 16),
            field("modelindex", DeltaType.Integer, 40, 16),
            // Custom scale and animtime use u8 * 0.1.
            field("scale", DeltaType.Float, 64, 8, pre = 4000, post = 400),
            field("body", DeltaType.Integer, 100, 8),
            field("rendercolor.r", DeltaType.Byte, 80, 8),
            field("rendercolor.g", DeltaType.Byte, 81, 8),
            field("rendercolor.b", DeltaType.Byte, 82, 8),
            field("renderfx", DeltaType.Integer, 84, 8),
            field("renderamt", DeltaType.Integer, 76, 8),
            field("frame", DeltaType.Float, 48, 8),
            field("animtime", DeltaType.Float, 92, 8, pre = 4000, post = 400),
        )
}
