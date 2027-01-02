package vn.tv3.instructir.benchmark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.tv1.restoration.RestorationEngine

class DeviceInfoTest {

    @Test
    fun emulatorDetection_recognizesAospEmulator() {
        val isEmulator = DeviceInfo.isEmulator(
            fingerprint = "google/sdk_gphone64_x86_64/emu64xa:15/AE3A.240806.036/12202796:userdebug/dev-keys",
            model = "sdk_gphone64_x86_64",
            manufacturer = "Google",
            brand = "google",
            device = "emu64xa",
            product = "sdk_gphone64_x86_64",
            hardware = "ranchu",
        )

        assertTrue(isEmulator)
    }

    @Test
    fun emulatorDetection_rejectsRealPhoneBuild() {
        val isEmulator = DeviceInfo.isEmulator(
            fingerprint = "samsung/dm3qksx/dm3qksx:14/UP1A.231005.007/S918BXXU5CXG1:user/release-keys",
            model = "SM-S918B",
            manufacturer = "samsung",
            brand = "samsung",
            device = "dm3qksx",
            product = "dm3qksx",
            hardware = "qcom",
        )

        assertFalse(isEmulator)
    }

    @Test
    fun deviceLabel_marksEmulatorCpu() {
        val label = deviceLabel(
            DeviceInfo(model = "sdk_gphone64_x86_64", isEmulator = true),
            RestorationEngine.Backend.CPU,
        )

        assertEquals("Emulator CPU", label)
    }

    @Test
    fun deviceLabel_usesPlainBackendNameOnRealDevice() {
        assertEquals(
            "CPU",
            deviceLabel(
                DeviceInfo(model = "SM-S918B", isEmulator = false),
                RestorationEngine.Backend.CPU,
            ),
        )
        assertEquals(
            "GPU (máy thật)",
            deviceLabel(
                DeviceInfo(model = "SM-S918B", isEmulator = false),
                RestorationEngine.Backend.GPU,
            ),
        )
    }
}
