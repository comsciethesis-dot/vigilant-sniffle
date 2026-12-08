package com.vedit.engine.render.plan

import com.vedit.engine.render.codec.EmulatorCheck
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmulatorCheckTest {
    @Test fun emulatorImagesAreDetected() {
        assertTrue(EmulatorCheck.isEmulator("ranchu", "sdk_gphone64_x86_64", "google/sdk_gphone64_x86_64/emu64xa:16/BE2A/1:userdebug/dev-keys"))
        assertTrue(EmulatorCheck.isEmulator("goldfish", "sdk", "generic/sdk/generic:9/x"))
    }

    @Test fun theOwnersPhoneIsNotAnEmulator() {
        // Values as the GT 50 Pro reports them (DEVICE_REPORT.txt: hardware mt6899).
        assertFalse(EmulatorCheck.isEmulator("mt6899", "X6891-OP", "Infinix/X6891-OP/Infinix-X6891:16/BP2A/250905:user/release-keys"))
    }
}
