package com.yanny.archflow.lang.ada.gpr;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GprProjectTest {
    private static final Map<String, String> FILES = Map.of(
            "conditions.gpr", """
                    abstract project Conditions is
                       type Target_Type is ("windows", "linux");
                       Target : Target_Type := external ("TARGET", "windows");
                       Build := external ("BUILD");
                       package Compiler is
                          case Target is
                             when "windows" => for Default_Switches ("ada") use ("-g");
                             when others => null;
                          end case;
                       end Compiler;
                    end Conditions;
                    """,
            "lib/lib.gpr", """
                    library project Lib is
                       for Source_Dirs use ("src/**");
                       for Excluded_Source_Files use ("old.adb");
                    end Lib;
                    """,
            "app/app.gpr", """
                    with "../lib/lib.gpr";
                    project App extends "../conditions.gpr" is
                       Common := ("src", "shared");
                       for Source_Dirs use Common;
                       case Conditions.Target is
                          when "windows" =>
                             for Source_Dirs use App'Source_Dirs & ("src/win");
                          when "linux" | "other" =>
                             for Source_Dirs use App'Source_Dirs & ("src/" & Conditions.Target);
                       end case;
                    end App;
                    """);

    private static GprProject load(Map<String, String> scenario) {
        return GprProject.load("app/app.gpr", FILES::get, scenario);
    }

    @Test
    void sourceDirectoriesFollowWithExtendsCaseAndScenario() {
        GprProject windows = load(Map.of("BUILD", "debug"));
        GprProject linux = load(Map.of("BUILD", "debug", "TARGET", "linux"));

        assertEquals(List.of("app/src", "app/shared", "app/src/win", "lib/src"), windows.directories());
        assertTrue(windows.contains("app/src/win/io.adb"));
        assertFalse(windows.contains("app/src/linux/io.adb"));
        assertTrue(linux.contains("app/src/linux/io.adb"));
        assertTrue(linux.contains("lib/src/deep/inner/util.ads"));
        assertFalse(linux.contains("lib/src/deep/old.adb"));
        assertFalse(linux.contains("app/other/x.adb"));
    }

    @Test
    void aScenarioVariableWithoutDefaultNeedsAValue() {
        GprException missing = assertThrows(GprException.class, () -> load(Map.of()));

        assertEquals("The scenario variable BUILD has no value; pass -XBUILD=VALUE", missing.getMessage());
    }
}
