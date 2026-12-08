package no.chloride.test;

import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;

/**
 * Server side: Chloride is a client-only mod ({@code "environment": "client"}), so a server – here the GameTest
 * server – must start without it and without any of its classes being touched.
 */
public class ChlorideServerTests {
	@GameTest(maxTicks = 20)
	public void serverStartsWithoutChloride(GameTestHelper helper) {
		FabricLoader loader = FabricLoader.getInstance();
		if (loader.getEnvironmentType() != EnvType.SERVER) {
			throw helper.assertionException("expected the GameTest server environment, got " + loader.getEnvironmentType());
		}
		if (loader.isModLoaded("chloride")) {
			throw helper.assertionException("Chloride is client-only and must not load on a server");
		}
		helper.succeed();
	}
}
