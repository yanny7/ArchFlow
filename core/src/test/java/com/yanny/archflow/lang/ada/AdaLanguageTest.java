package com.yanny.archflow.lang.ada;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdaLanguageTest {
    @Test
    void packagesHoldTypesWithTheirOperationsAndCallsResolveThroughUseInstancesAndPrefixes() {
        assertEquals("""
                module Lists lists.adb:1-17
                  method <clinit>() 16-16
                    16 call external Init
                  type Ext lists.ads:12-12
                  type Guard lists.ads:13-15
                    method Wait() lists.adb:3-6
                  type Iface lists.ads:10-10
                    method Op(Iface) 11-11
                  type List lists.ads:5-5
                    method Append(List,Element) 7-7
                    method Clear(List) 9-9
                    method Length(List) lists.adb:9-14
                      12 call external Visit
                      11 return
                  type Single lists.ads:16-16
                module Shapes shapes.ads:1-3
                  method Log(Integer) 2-2
                  module Circles shapes-circles.adb:1-62
                    method Helper() shapes-circles-helper.adb:2-22
                      9 switch select
                        case Worker.Start (1)
                          10 call Shapes.Circles.Worker#Start(Integer)
                        case delay 2.0
                      14 switch select
                        case when Ready
                        case terminate
                      20 call Shapes.Circles.Shape#Draw(Shape,Natural)
                      21 return
                    type Circle shapes-circles.ads:9-11
                      method Area(Circle) shapes-circles.adb:2-5
                        4 return
                    type Lock shapes-circles.ads:18-22
                      method Take() shapes-circles.adb:55-58
                    type Shape shapes-circles.ads:4-6
                      method Area(Shape) 7-7
                      method Draw(Shape,Natural) shapes-circles.adb:7-45
                        8 call Shapes.Circles.Shape#Area(Shape)
                        11 call external Put_Line
                        14 loop for I in 1 .. Times
                          15 if
                            X > 1.0
                            else
                              17 if
                                X < 0.0
                                  18 throw Constraint_Error
                                else
                                  20 call Shapes.Circles.Shape#Area(Shape)
                                  20 call external Ada.Text_IO.Put_Line
                        23 loop while X > 0.0
                        26 switch Times
                          case 0 | 1
                            27 call Lists.List#Append(List,Element)
                          default
                        33 call Lists.List#Clear(List)
                        35 switch select
                          case accept Start
                          case delay 1.0
                        41 if
                          when E : Constraint_Error
                            42 call Shapes#Log(Integer)
                        43 if
                          when others
                            44 throw raise
                      method Old_Draw(Shape) 14-14
                        14 call Shapes.Circles.Shape#Draw(Shape,Natural)
                    type Worker shapes-circles.ads:15-17
                      method <body>() shapes-circles.adb:47-52
                      method Start(Integer) 16-16
                call Shapes.Circles#Helper() -> Shapes.Circles.Shape#Draw(Shape,Natural)
                call Shapes.Circles#Helper() -> Shapes.Circles.Worker#Start(Integer)
                call Shapes.Circles.Shape#Draw(Shape,Natural) -> Lists.List#Append(List,Element)
                call Shapes.Circles.Shape#Draw(Shape,Natural) -> Lists.List#Clear(List)
                call Shapes.Circles.Shape#Draw(Shape,Natural) -> Shapes#Log(Integer)
                call Shapes.Circles.Shape#Draw(Shape,Natural) -> Shapes.Circles.Shape#Area(Shape)
                call Shapes.Circles.Shape#Old_Draw(Shape) -> Shapes.Circles.Shape#Draw(Shape,Natural)
                dependency Lists.Ext -> Lists.Iface
                dependency Lists.Ext -> Lists.List
                dependency Shapes.Circles -> Lists
                dependency Shapes.Circles.Circle -> Shapes.Circles.Shape
                dependency Shapes.Circles.Shape -> Lists.List
                override Shapes.Circles.Circle#Area(Circle) -> Shapes.Circles.Shape#Area(Shape)""", AdaFixtures.dump("structure"));
    }

    @Test
    void testsAreInTestDirectoriesOrTestUnits() {
        AdaLanguage language = new AdaLanguage();

        assertTrue(language.isTest("kernel/tests/runner.adb"));
        assertTrue(language.isTest("src/test_parser.adb"));
        assertTrue(language.isTest("src/parser_test.ads"));
        assertFalse(language.isTest("src/testing.adb"));
    }
}
