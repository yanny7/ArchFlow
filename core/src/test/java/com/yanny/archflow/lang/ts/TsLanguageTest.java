package com.yanny.archflow.lang.ts;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TsLanguageTest {
    @Test
    void directoriesHoldModulesWithTypesFunctionsAndFlows() {
        assertEquals("""
                package app
                  module flow.ts app/flow.ts:1-57
                    method <clinit>() 57-57
                      57 call app/flow.ts#walk()
                    method describe() 51-53
                      52 call external String()
                      52 return
                    method next() 47-49
                      48 return
                    method run() 55-55
                      55 call app/flow.ts#walk()
                    method skip() 44-45
                    method visit() 41-42
                    method walk() 1-39
                      2 loop for (let i = 0; i < items.length; i++)
                        3 call app/flow.ts#visit()
                      5 loop for (const item of items)
                        6 if
                          item
                            7 call app/flow.ts#visit()
                          mode > 1
                            9 call app/flow.ts#skip()
                          else
                            11 call app/flow.ts#visit()
                      14 switch mode
                        case 1
                        case 2
                          17 call app/flow.ts#visit()
                        default
                          20 call app/flow.ts#skip()
                      22 loop while (mode > 0)
                        23 call app/flow.ts#next()
                      25 loop do while (mode < 0)
                        26 call app/flow.ts#skip()
                      29 call app/flow.ts#visit()
                      30 if
                        catch (e)
                          31 call app/flow.ts#describe()
                          31 throw new Error()
                      37 call app/flow.ts#walk()$done()
                      38 if
                        mode > 0
                          38 call app/flow.ts#next()
                        else
                      38 return
                      method done() 33-36
                        34 call app/flow.ts#visit()
                        35 return
                  package shapes
                    module circle.tsx app/shapes/circle.tsx:1-23
                      type Circle 3-17
                        method <clinit>() 4-4
                          4 call app/shapes/circle.tsx.Circle#create()
                        method area() 6-8
                          7 return
                        method create() 14-16
                          15 return
                        method onClick() 10-12
                          11 call app/shapes/shape.ts.Base#resize()
                      module Geometry 19-23
                        method unit() 20-22
                          21 call app/shapes/circle.tsx.Circle
                          21 return
                    module shape.ts app/shapes/shape.ts:1-36
                      type Base 13-36
                        method <instance-init>() 15-15
                          15 call external new Map()
                        method area() 20-20
                        method constructor() 17-18
                        method get size() 22-24
                          23 call app/shapes/shape.ts.Base#area()
                          23 return
                        method resize() 31-35
                          32 if
                            exact
                              33 call external this.cache.clear()
                        method set size() 26-28
                          27 call app/shapes/shape.ts.Base#resize()
                      type Label 8-11
                      type Named 6-6
                      type Shape 1-4
                        method area() 2-2
                call app/flow.ts#<clinit>() -> app/flow.ts#walk()
                call app/flow.ts#run() -> app/flow.ts#walk()
                call app/flow.ts#walk() -> app/flow.ts#describe()
                call app/flow.ts#walk() -> app/flow.ts#next()
                call app/flow.ts#walk() -> app/flow.ts#skip()
                call app/flow.ts#walk() -> app/flow.ts#visit()
                call app/flow.ts#walk() -> app/flow.ts#walk()$done()
                call app/flow.ts#walk()$done() -> app/flow.ts#visit()
                call app/shapes/circle.tsx.Circle#<clinit>() -> app/shapes/circle.tsx.Circle#create()
                call app/shapes/circle.tsx.Circle#onClick() -> app/shapes/shape.ts.Base#resize()
                call app/shapes/circle.tsx.Geometry#unit() -> app/shapes/circle.tsx.Circle
                call app/shapes/shape.ts.Base#get size() -> app/shapes/shape.ts.Base#area()
                call app/shapes/shape.ts.Base#set size() -> app/shapes/shape.ts.Base#resize()
                dependency app/shapes/circle.tsx.Circle -> app/shapes/shape.ts.Base
                dependency app/shapes/circle.tsx.Geometry -> app/shapes/circle.tsx.Circle
                dependency app/shapes/shape.ts.Base -> app/shapes/shape.ts.Shape
                dependency app/shapes/shape.ts.Named -> app/shapes/shape.ts.Label
                dependency app/shapes/shape.ts.Named -> app/shapes/shape.ts.Shape
                override app/shapes/circle.tsx.Circle#area() -> app/shapes/shape.ts.Base#area()
                override app/shapes/circle.tsx.Circle#area() -> app/shapes/shape.ts.Shape#area()
                override app/shapes/shape.ts.Base#area() -> app/shapes/shape.ts.Shape#area()""", TsFixtures.dump("structure"));
    }

    @Test
    void importsResolveThroughRelativePathsWorkspacePackagesAndReexports() {
        assertEquals("""
                package app
                  package ui
                    module panel.tsx app/ui/panel.tsx:1-5
                      method Panel() 3-5
                        4 call app/ui/view.tsx.View#render()
                        4 return
                    module view.tsx app/ui/view.tsx:1-30
                      method Label() 25-30
                        26 call libs/core/src/store.ts.Store
                        27 call libs/core/src/format.ts#format()
                        27 call libs/core/src/store.ts.Store#set()
                        28 call ? props.onChange()
                        29 return
                      type View 8-23
                        method changed() 14-18
                          15 call external this.setState()
                          16 call libs/core/src/format.ts#format()
                          16 call libs/core/src/store.ts.Store#set()
                          17 call libs/core/src/legacy.d.ts.legacy.Helper#help()
                        method constructor() 9-12
                          10 call external super()
                          11 call libs/core/src/store.ts.Store#add()
                        method render() 20-22
                          21 call libs/core/src/format.ts#plain()
                          21 call app/ui/panel.tsx#Panel()
                          21 call libs/core/src/legacy.d.ts#legacy()
                          21 call app/ui/view.tsx#Label()
                          21 return
                package libs
                  package core
                    package src
                      module format.ts libs/core/src/format.ts:1-7
                        method format() 1-3
                          2 call external String()
                          2 return
                        method plain() 5-7
                          6 call libs/core/src/format.ts#format()
                          6 return
                      module index.ts libs/core/src/index.ts:1-2
                      module legacy.d.ts libs/core/src/legacy.d.ts:1-7
                        method legacy() 1-1
                        module legacy 2-6
                          type Helper 3-5
                            method help() 4-4
                      module store.ts libs/core/src/store.ts:1-17
                        type Listener 1-3
                          method changed() 2-2
                        type Store 5-17
                          method add() 8-10
                            9 call external this.listeners.push()
                          method set() 12-16
                            13 loop for (const listener of this.listeners)
                              14 call libs/core/src/store.ts.Listener#changed()
                call app/ui/panel.tsx#Panel() -> app/ui/view.tsx.View#render()
                call app/ui/view.tsx#Label() -> libs/core/src/format.ts#format()
                call app/ui/view.tsx#Label() -> libs/core/src/store.ts.Store
                call app/ui/view.tsx#Label() -> libs/core/src/store.ts.Store#set()
                call app/ui/view.tsx.View#changed() -> libs/core/src/format.ts#format()
                call app/ui/view.tsx.View#changed() -> libs/core/src/legacy.d.ts.legacy.Helper#help()
                call app/ui/view.tsx.View#changed() -> libs/core/src/store.ts.Store#set()
                call app/ui/view.tsx.View#constructor() -> libs/core/src/store.ts.Store#add()
                call app/ui/view.tsx.View#render() -> app/ui/panel.tsx#Panel()
                call app/ui/view.tsx.View#render() -> app/ui/view.tsx#Label()
                call app/ui/view.tsx.View#render() -> libs/core/src/format.ts#plain()
                call app/ui/view.tsx.View#render() -> libs/core/src/legacy.d.ts#legacy()
                call libs/core/src/format.ts#plain() -> libs/core/src/format.ts#format()
                call libs/core/src/store.ts.Store#set() -> libs/core/src/store.ts.Listener#changed()
                dependency app/ui/panel.tsx -> app/ui/view.tsx.View
                dependency app/ui/view.tsx -> libs/core/src/format.ts
                dependency app/ui/view.tsx -> libs/core/src/store.ts.Store
                dependency app/ui/view.tsx.View -> app/ui/panel.tsx
                dependency app/ui/view.tsx.View -> libs/core/src/format.ts
                dependency app/ui/view.tsx.View -> libs/core/src/legacy.d.ts
                dependency app/ui/view.tsx.View -> libs/core/src/legacy.d.ts.legacy.Helper
                dependency app/ui/view.tsx.View -> libs/core/src/store.ts.Listener
                dependency app/ui/view.tsx.View -> libs/core/src/store.ts.Store
                dependency libs/core/src/index.ts -> libs/core/src/format.ts
                dependency libs/core/src/index.ts -> libs/core/src/store.ts
                dependency libs/core/src/store.ts.Store -> libs/core/src/store.ts.Listener
                override app/ui/view.tsx.View#changed() -> libs/core/src/store.ts.Listener#changed()""", TsFixtures.dump("linking"));
    }

    @Test
    void namedNestedFunctionsAreMethodsInsideTheirFunctionAndDestructuredLocalsKeepTheirTypes() {
        assertEquals("""
                package app
                  module list.tsx app/list.tsx:1-34
                    method Editor() 31-34
                      33 call ? onSubmit()
                      33 return
                    method List() 10-29
                      11 call external useState()
                      21 call app/list.tsx#List()$refresh()
                      20 call external useEffect()
                      23 call external items.filter()
                      26 call app/list.tsx#List()$Row()
                      26 call external visible.map()
                      27 call app/list.tsx#List()$add()
                      27 call app/list.tsx#Editor()
                      25 return
                      method Row() 24-24
                        24 call app/list.tsx#List()$add()
                      method add() 12-15
                        13 call app/store.ts.Store#save()
                        14 call app/list.tsx#List()$refresh()
                        12 call external useCallback()
                      method refresh() 16-19
                        17 call app/store.ts.Store#load()
                        17 call ? setItems()
                        18 call app/list.tsx.ListProps#onDone()
                    type ListProps 4-8
                      method onDone() 7-7
                  module store.ts app/store.ts:1-8
                    type Store 1-8
                      method load() 5-7
                        6 return
                      method save() 2-3
                call app/list.tsx#List() -> app/list.tsx#Editor()
                call app/list.tsx#List() -> app/list.tsx#List()$Row()
                call app/list.tsx#List() -> app/list.tsx#List()$add()
                call app/list.tsx#List() -> app/list.tsx#List()$refresh()
                call app/list.tsx#List()$Row() -> app/list.tsx#List()$add()
                call app/list.tsx#List()$add() -> app/list.tsx#List()$refresh()
                call app/list.tsx#List()$add() -> app/store.ts.Store#save()
                call app/list.tsx#List()$refresh() -> app/list.tsx.ListProps#onDone()
                call app/list.tsx#List()$refresh() -> app/store.ts.Store#load()
                dependency app/list.tsx -> app/store.ts.Store
                dependency app/list.tsx.ListProps -> app/store.ts.Store""", TsFixtures.dump("react"));
    }

    @Test
    void testsAreInTestDirectoriesOrSpecFiles() {
        TsLanguage language = new TsLanguage();

        assertTrue(language.isTest("test/editor/utils.ts"));
        assertTrue(language.isTest("src/app/__tests__/view.tsx"));
        assertTrue(language.isTest("src/app/view.spec.tsx"));
        assertTrue(language.isTest("src/app/store.test.js"));
        assertFalse(language.isTest("src/app/testing.ts"));
        assertFalse(language.isTest("src/test.ts"));
    }
}
