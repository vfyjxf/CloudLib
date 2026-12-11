package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.exception.NoConversionPathException;
import dev.vfyjxf.cloudlib.api.unit.exception.RuleConflictException;
import dev.vfyjxf.cloudlib.api.unit.preset.FluidUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.GtUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.ItemUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.TicUnit;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies structural conservation of matter guarantees in non-lossy mode:
 * cycle rejection, material-override cross-family consistency, intra-family isolation,
 * multi-family transitive bridges, and one-way lossy isolation.
 */
class ConservationTest {

    private static final Namespace quartz = Namespace.ofMc("quartz");
    private static final UnitFamily<ConservationTest> gasFamily = UnitFamily.matter(Namespace.ofMc("gas"));
    private static final Unit<ConservationTest> gasMb = Unit.of(gasFamily, Namespace.ofMc("gas_millibucket"));
    private static final Unit<ConservationTest> gasBucket = Unit.of(gasFamily, Namespace.ofMc("gas_bucket"));

    @Test
    void conflictingIntraFamilyCycleIsRejectedAtBuildTime() {
        UnitConverter.Builder builder = UnitConverter.builder()
                .add(ItemUnit.pack())
                // block=9 ingot, ingot=9 nugget => block must be 81 nugget, not 64
                .convert(ItemUnit.block, ItemUnit.nugget).by(64);

        assertThrows(RuleConflictException.class, builder::build);
    }

    @Test
    void consistentIntraFamilyCycleIsAcceptedAndConserved() {
        UnitConverter converter = UnitConverter.builder()
                .add(ItemUnit.pack())
                .convert(ItemUnit.block, ItemUnit.nugget).by(81)
                .build();

        assertEquals(Ratio.of(81), converter.convert(1, ItemUnit.block, ItemUnit.nugget).value());
        assertEquals(
            Ratio.of(1),
            converter.quantity(1, ItemUnit.block).to(ItemUnit.ingot).to(ItemUnit.nugget).to(ItemUnit.block).value()
        );
    }

    @Test
    void conflictingBottleOverrideIsCaughtAtBuildTime() {
        // FluidUnit has bucket=1000 mB and bucket=3 bottle => bottle=1000/3 mB.
        // Adding bottle=250 mB without overriding bucket->bottle forms a non-conserved cycle!
        UnitConverter.Builder broken = UnitConverter.builder()
                .add(FluidUnit.pack())
                .convert(FluidUnit.bottle, FluidUnit.millibucket).by(250);

        assertThrows(RuleConflictException.class, broken::build);

        // Properly overriding bucket->bottle = 4 preserves conservation (4 * 250 = 1000).
        UnitConverter valid = UnitConverter.builder()
                .add(FluidUnit.pack())
                .convert(FluidUnit.bucket, FluidUnit.bottle).by(4)
                .build();

        assertEquals(Ratio.of(250), valid.convert(1, FluidUnit.bottle, FluidUnit.millibucket).value());
        assertEquals(
            Ratio.of(1),
            valid.quantity(1, FluidUnit.bucket).to(FluidUnit.bottle).to(FluidUnit.millibucket).to(FluidUnit.bucket).value()
        );
    }

    @Test
    void materialOverrideRemainsConservedAcrossFamiliesWithGtPack() {
        // 4-ingot block (quartz) with GT convention: 1 quartz block = 4 ingots = 576 mB across all paths
        UnitConverter converter = UnitConverter.builder()
                .add(ItemUnit.pack())
                .add(FluidUnit.pack())
                .add(GtUnit.pack())
                .convert(ItemUnit.block, ItemUnit.ingot).forMaterial(quartz).by(4)
                .build();

        Quantity<FluidUnit> direct = converter.quantity(1, ItemUnit.block).toCross(FluidUnit.millibucket, quartz);
        Quantity<FluidUnit> viaIngot = converter.quantity(1, ItemUnit.block)
                .to(ItemUnit.ingot, quartz)
                .toCross(FluidUnit.millibucket, quartz);

        assertEquals(Ratio.of(576), direct.value());
        assertEquals(direct.value(), viaIngot.value());
        assertEquals(
            Ratio.of(1),
            direct.toCross(ItemUnit.block, quartz).value()
        );
    }

    @Test
    void isolatedIntraFamilyComponentsCannotSmuggleThroughCrossFamilyBridge() {
        // TicUnit bridges ingot->mB (90) and gem->mB (100), but ingot and gem are disconnected inside ItemUnit.
        UnitConverter converter = UnitConverter.builder()
                .add(ItemUnit.pack())
                .add(FluidUnit.pack())
                .add(TicUnit.pack())
                .build();

        assertTrue(converter.canConvert(ItemUnit.ingot, FluidUnit.millibucket));
        assertTrue(converter.canConvert(ItemUnit.gem, FluidUnit.millibucket));
        assertFalse(converter.canConvert(ItemUnit.ingot, ItemUnit.gem));
        assertThrows(NoConversionPathException.class, () -> converter.convert(1, ItemUnit.ingot, ItemUnit.gem));
    }

    @Test
    void multiFamilyCrossBridgeRejectsConflictingCycleAndConservesConsistentCycle() {
        UnitConverter.Builder conflicting = UnitConverter.builder()
                .add(ItemUnit.pack())
                .add(FluidUnit.pack())
                .convert(gasBucket, gasMb).by(1000)
                .convert(ItemUnit.ingot, FluidUnit.millibucket).by(144)
                .convert(FluidUnit.millibucket, gasMb).by(1)
                .convert(ItemUnit.ingot, gasMb).by(100);

        assertThrows(RuleConflictException.class, conflicting::build);

        UnitConverter valid = UnitConverter.builder()
                .add(ItemUnit.pack())
                .add(FluidUnit.pack())
                .convert(gasBucket, gasMb).by(1000)
                .convert(ItemUnit.ingot, FluidUnit.millibucket).by(144)
                .convert(FluidUnit.millibucket, gasMb).by(1)
                .build();

        UnitValue<ItemUnit> oneBlock = UnitValue.of(1, ItemUnit.block);
        UnitValue<ConservationTest> inGasBucket = valid.convert(oneBlock, gasBucket);
        assertEquals(Ratio.of(1296, 1000), inGasBucket.value());
        assertEquals(oneBlock, valid.convert(inGasBucket, ItemUnit.block));
    }

    @Test
    void exactPathAlwaysWinsOverLossyShortcut() {
        // Exact path: block -> ingot -> nugget = 81; lossy shortcut: block -> nugget = 80
        UnitConverter converter = UnitConverter.builder()
                .add(ItemUnit.pack())
                .convert(ItemUnit.block, ItemUnit.nugget).byApproximate(80)
                .build();

        Quantity<ItemUnit> result = converter.convert(1, ItemUnit.block, ItemUnit.nugget);
        assertTrue(result.isExact());
        assertEquals(Ratio.of(81), result.value());
    }

    @Test
    void materialAwareQuantityAddAndDecomposeRespectOverrides() {
        UnitConverter converter = UnitConverter.builder()
                .add(ItemUnit.pack())
                .convert(ItemUnit.block, ItemUnit.ingot).forMaterial(quartz).by(4)
                .build();

        // 1 quartz block + 2 quartz ingots = 6 quartz ingots (not 11!)
        Quantity<ItemUnit> sum = converter.quantity(2, ItemUnit.ingot)
                .add(converter.quantity(1, ItemUnit.block), quartz);
        assertEquals(Ratio.of(6), sum.value());

        // 10 quartz ingots = 2 quartz blocks + 2 quartz ingots
        var parts = converter.formatter().decompose(
            converter.quantity(10, ItemUnit.ingot),
            quartz,
            ItemUnit.block,
            ItemUnit.ingot
        );
        assertEquals(2, parts.size());
        assertEquals(Ratio.of(2), parts.get(0).value());
        assertEquals(ItemUnit.block, parts.get(0).unit());
        assertEquals(Ratio.of(2), parts.get(1).value());
        assertEquals(ItemUnit.ingot, parts.get(1).unit());
    }
}
