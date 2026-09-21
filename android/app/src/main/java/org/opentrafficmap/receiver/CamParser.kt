package org.opentrafficmap.receiver

/**
 * Extracts vehicle-status fields from the ETSI CAM UPER payload.
 *
 * The app otherwise uses only the GeoNetworking header. This parser reads the
 * optional CAM acceleration-control and low-frequency exterior-lights fields.
 */
object CamParser {

    data class Status(
        val brakePedalEngaged: Boolean? = null,
        val acceleratorPedalEngaged: Boolean? = null,
        val emergencyBrakeEngaged: Boolean? = null,
        val cruiseControlEngaged: Boolean? = null,
        val lights: Int? = null,
    ) {
        fun labels(): List<String> = buildList {
            brakePedalEngaged?.let { add("brake pedal ${if (it) "on" else "off"}") }
            acceleratorPedalEngaged?.let { add("accelerator pedal ${if (it) "on" else "off"}") }
            emergencyBrakeEngaged?.let { add("emergency brake ${if (it) "on" else "off"}") }
            cruiseControlEngaged?.let { add("cruise control ${if (it) "on" else "off"}") }
            lights?.let {
                if (it == 0) add("all lights off")
                if (it and LEFT_INDICATOR != 0) add("left indicator")
                if (it and RIGHT_INDICATOR != 0) add("right indicator")
                if (it and LOW_BEAM != 0) add("low beam")
                if (it and HIGH_BEAM != 0) add("high beam")
                if (it and DAYTIME_RUNNING != 0) add("daytime lights")
                if (it and REVERSE != 0) add("reverse light")
                if (it and FOG != 0) add("fog light")
                if (it and PARKING != 0) add("parking lights")
            }
        }
    }

    /**
     * @param p full 802.11 frame payload
     * @param btpOff byte offset of the 4-byte BTP-B header within [p]
     */
    fun extractStatus(p: ByteArray, btpOff: Int): Status? {
        val itsStart = btpOff + 4
        if (itsStart + 8 > p.size) return null
        if ((p[itsStart].toInt() and 0xFF) != 2 ||
            (p[itsStart + 1].toInt() and 0xFF) != 2) return null
        return try {
            parse(Bits(p, itsStart + 8))
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun parse(b: Bits): Status? {
        b.bit() // CamParameters extension marker
        val lowFrequencyPresent = b.bit() == 1
        b.bit() // specialVehicleContainer present

        b.bit() // BasicContainer extension marker
        b.skip(8 + 123) // station type + reference position

        if (b.bit() == 1) return null // HighFrequencyContainer extension choice
        if (b.bit() == 1) return null // RSU rather than vehicle container

        val accelerationControlPresent = b.bit() == 1
        val lanePositionPresent = b.bit() == 1
        val steeringWheelAnglePresent = b.bit() == 1
        val lateralAccelerationPresent = b.bit() == 1
        val verticalAccelerationPresent = b.bit() == 1
        val performanceClassPresent = b.bit() == 1
        val tollingZonePresent = b.bit() == 1

        // BasicVehicleContainerHighFrequency mandatory fields.
        b.skip(19 + 21 + 2 + 13 + 6)
        b.skip(16 + 19 + 3 + 20)

        var brakePedalEngaged: Boolean? = null
        var acceleratorPedalEngaged: Boolean? = null
        var emergencyBrakeEngaged: Boolean? = null
        var cruiseControlEngaged: Boolean? = null
        if (accelerationControlPresent) {
            brakePedalEngaged = b.bit() == 1
            acceleratorPedalEngaged = b.bit() == 1
            emergencyBrakeEngaged = b.bit() == 1
            b.skip(2) // collision warning, ACC
            cruiseControlEngaged = b.bit() == 1
            b.bit() // speed limiter
        }
        if (lanePositionPresent) b.skip(4)
        if (steeringWheelAnglePresent) b.skip(17)
        if (lateralAccelerationPresent) b.skip(16)
        if (verticalAccelerationPresent) b.skip(16)
        if (performanceClassPresent) b.skip(3)
        if (tollingZonePresent) {
            val tollingZoneIdPresent = b.bit() == 1
            b.skip(31 + 32 + if (tollingZoneIdPresent) 27 else 0)
        }

        var lights: Int? = null
        if (lowFrequencyPresent) {
            if (b.bit() == 1) {
                return Status(
                    brakePedalEngaged,
                    acceleratorPedalEngaged,
                    emergencyBrakeEngaged,
                    cruiseControlEngaged,
                )
            }
            b.skip(4) // VehicleRole
            lights = b.bits(8)
        }

        return Status(
            brakePedalEngaged,
            acceleratorPedalEngaged,
            emergencyBrakeEngaged,
            cruiseControlEngaged,
            lights,
        )
    }

    private class Bits(private val bytes: ByteArray, startByte: Int) {
        private var pos = startByte * 8

        fun bit(): Int {
            require(pos / 8 < bytes.size) { "Unexpected end of CAM payload" }
            return ((bytes[pos / 8].toInt() ushr (7 - pos % 8)) and 1).also { pos++ }
        }

        fun bits(count: Int): Int = (0 until count).fold(0) { value, _ ->
            (value shl 1) or bit()
        }

        fun skip(count: Int) {
            require(pos + count <= bytes.size * 8) { "Unexpected end of CAM payload" }
            pos += count
        }
    }

    private const val LOW_BEAM = 0x80
    private const val HIGH_BEAM = 0x40
    private const val LEFT_INDICATOR = 0x20
    private const val RIGHT_INDICATOR = 0x10
    private const val DAYTIME_RUNNING = 0x08
    private const val REVERSE = 0x04
    private const val FOG = 0x02
    private const val PARKING = 0x01
}
