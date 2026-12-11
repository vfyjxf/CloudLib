package dev.vfyjxf.cloudlib.api.unit;

import dev.vfyjxf.cloudlib.api.unit.exception.RuleConflictException;
import dev.vfyjxf.cloudlib.api.unit.preset.EnergyUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.FluidUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.ItemUnit;
import dev.vfyjxf.cloudlib.api.unit.preset.TimeUnit;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PredefinedUnitsTest {

    @Test
    void timeUnits() {
        assertEquals(Namespace.ofMc("time"), TimeUnit.family.id());
        assertEquals(UnitFamily.Kind.measure, TimeUnit.family.kind());
        assertEquals(Namespace.ofMc("tick"), TimeUnit.tick.id());
        assertEquals(Namespace.ofMc("second"), TimeUnit.second.id());
        assertEquals(Namespace.ofMc("minute"), TimeUnit.minute.id());
        assertEquals(Namespace.ofMc("hour"), TimeUnit.hour.id());
        assertEquals(TimeUnit.family, TimeUnit.tick.family());

        UnitConverter converter = UnitConverter.builder().add(TimeUnit.pack()).build();
        assertEquals(Ratio.of(72000), converter.convert(1, TimeUnit.hour, TimeUnit.tick).value());
        assertEquals(Ratio.of(1200), converter.convert(1, TimeUnit.minute, TimeUnit.tick).value());
        assertEquals(Ratio.of(20), converter.convert(1, TimeUnit.second, TimeUnit.tick).value());
    }

    @Test
    void timeRulesAreFixed() {
        UnitConverter.Builder builder = UnitConverter.builder().add(TimeUnit.pack());
        assertThrows(RuleConflictException.class, () -> builder.convert(TimeUnit.hour, TimeUnit.minute).by(30));
        assertThrows(
            RuleConflictException.class,
            () -> builder.convert(TimeUnit.second, TimeUnit.tick).fixed().by(20)
        );
    }

    @Test
    void energyUnits() {
        assertEquals(Namespace.ofMc("energy"), EnergyUnit.family.id());
        assertEquals(UnitFamily.Kind.measure, EnergyUnit.family.kind());
        assertEquals(Namespace.ofMc("eu"), EnergyUnit.eu.id());
        assertEquals(Namespace.ofMc("fe"), EnergyUnit.fe.id());

        UnitConverter converter = UnitConverter.builder().add(EnergyUnit.pack()).build();
        assertEquals(Ratio.of(4), converter.convert(1, EnergyUnit.eu, EnergyUnit.fe).value());
        assertEquals(Ratio.of(1, 4), converter.convert(1, EnergyUnit.fe, EnergyUnit.eu).value());
    }

    @Test
    void energyRuleIsOverridable() {
        UnitConverter converter = UnitConverter.builder().add(EnergyUnit.pack())
                .convert(EnergyUnit.eu, EnergyUnit.fe).by(10).build();

        assertEquals(Ratio.of(10), converter.convert(1, EnergyUnit.eu, EnergyUnit.fe).value());
    }

    @Test
    void itemUnits() {
        assertEquals(Namespace.ofMc("item"), ItemUnit.family.id());
        assertEquals(UnitFamily.Kind.matter, ItemUnit.family.kind());
        assertEquals(Namespace.ofMc("ingot"), ItemUnit.ingot.id());
        assertEquals(Namespace.ofMc("block"), ItemUnit.block.id());
        assertEquals(Namespace.ofMc("nugget"), ItemUnit.nugget.id());
        assertEquals(Namespace.ofMc("dust"), ItemUnit.dust.id());
        assertEquals(Namespace.ofMc("small_dust"), ItemUnit.smallDust.id());
        assertEquals(Namespace.ofMc("tiny_dust"), ItemUnit.tinyDust.id());
        assertEquals(Namespace.ofMc("gem"), ItemUnit.gem.id());
        assertEquals(Namespace.ofMc("plate"), ItemUnit.plate.id());
        assertEquals(Namespace.ofMc("gear"), ItemUnit.gear.id());
        assertEquals(Namespace.ofMc("rod"), ItemUnit.rod.id());

        UnitConverter converter = UnitConverter.builder().add(ItemUnit.pack()).build();
        assertEquals(Ratio.of(9), converter.convert(1, ItemUnit.ingot, ItemUnit.nugget).value());
        assertEquals(Ratio.of(81), converter.convert(1, ItemUnit.block, ItemUnit.nugget).value());
        assertEquals(Ratio.of(1, 9), converter.convert(1, ItemUnit.ingot, ItemUnit.block).value());
        assertEquals(Ratio.of(4), converter.convert(1, ItemUnit.dust, ItemUnit.smallDust).value());
        assertEquals(Ratio.of(9), converter.convert(1, ItemUnit.dust, ItemUnit.tinyDust).value());
    }

    @Test
    void rulesExposeUnmodifiableJavaListView() {
        assertEquals(TimeUnit.rules.castToList(), TimeUnit.rulesAsList);
        assertEquals(3, TimeUnit.rulesAsList.size());
        assertThrows(UnsupportedOperationException.class, () -> TimeUnit.rulesAsList.clear());

        UnitPack pack = ItemUnit.pack();
        assertEquals(pack.rules().castToList(), pack.rulesAsList());
        assertThrows(UnsupportedOperationException.class, () -> pack.rulesAsList().clear());
    }

    @Test
    void fluidUnitsIncludingBottle() {
        assertEquals(Namespace.ofMc("fluid"), FluidUnit.family.id());
        assertEquals(UnitFamily.Kind.matter, FluidUnit.family.kind());
        assertEquals(Namespace.ofMc("millibucket"), FluidUnit.millibucket.id());
        assertEquals(Namespace.ofMc("bucket"), FluidUnit.bucket.id());
        assertEquals(Namespace.ofMc("bottle"), FluidUnit.bottle.id());
        assertEquals(Namespace.ofMc("droplet"), FluidUnit.droplet.id());

        UnitConverter converter = UnitConverter.builder().add(FluidUnit.pack()).build();
        assertEquals(Ratio.of(1000), converter.convert(1, FluidUnit.bucket, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(1, 1000), converter.convert(1, FluidUnit.millibucket, FluidUnit.bucket).value());
        assertEquals(Ratio.of(1000, 3), converter.convert(1, FluidUnit.bottle, FluidUnit.millibucket).value());
        assertEquals(Ratio.of(1000), converter.convert(3, FluidUnit.bottle, FluidUnit.millibucket).value());

        // Overriding bottle convention (e.g. Create 250 mB = 1/4 bucket)
        UnitConverter modpack = converter.toBuilder().convert(FluidUnit.bucket, FluidUnit.bottle).by(4).build();
        assertEquals(Ratio.of(250), modpack.convert(1, FluidUnit.bottle, FluidUnit.millibucket).value());
    }
}
