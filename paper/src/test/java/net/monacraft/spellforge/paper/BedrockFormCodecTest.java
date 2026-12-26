package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;

class BedrockFormCodecTest {
  URLClassLoader loader;
  BedrockFormCodec codec;
  Object definitions;

  @BeforeEach
  void setup() throws Exception {
    String jar = System.getProperty("bedrock.sdk.jar");
    assumeTrue(jar != null, "Optional authorized Floodgate runtime fixture");
    loader =
        new URLClassLoader(
            new java.net.URL[] {Path.of(jar).toUri().toURL()}, getClass().getClassLoader());
    codec = new BedrockFormCodec(loader);
    definitions =
        BedrockFormCodec.call(
            Class.forName("org.geysermc.cumulus.form.impl.FormDefinitions", true, loader),
            "instance");
  }

  @AfterEach
  void close() throws Exception {
    if (loader != null) loader.close();
  }

  Object definition(Object form) {
    return BedrockFormCodec.call(definitions, "definitionFor", form);
  }

  void answer(Object form, String raw) {
    BedrockFormCodec.call(definition(form), "handleFormResponse", form, raw);
  }

  @Test
  void serializesImagesAndProcessesSelection() {
    var selected = new AtomicInteger(-1);
    var form =
        codec.simple(
            "魔術",
            "選択",
            List.of(new BedrockFormCodec.Button("杖", "textures/monaspellforge/equipment.png")),
            selected::set,
            () -> {});
    String json =
        (String)
            BedrockFormCodec.call(
                BedrockFormCodec.call(definition(form), "codec"), "jsonData", form);
    assertTrue(json.contains("textures/monaspellforge/equipment.png"));
    answer(form, "0");
    assertEquals(0, selected.get());
  }

  @Test
  void rejectsInvalidAndCancelledResponse() {
    var count = new AtomicInteger();
    var closed = new AtomicInteger();
    var form =
        codec.simple(
            "選択",
            "",
            List.of(new BedrockFormCodec.Button("OK")),
            i -> count.incrementAndGet(),
            closed::incrementAndGet);
    answer(form, "100");
    answer(form, "null");
    assertEquals(0, count.get());
    assertEquals(1, closed.get());
    var cancel =
        codec.simple(
            "選択",
            "",
            List.of(new BedrockFormCodec.Button("OK")),
            i -> count.incrementAndGet(),
            closed::incrementAndGet);
    answer(cancel, "null");
    assertEquals(2, closed.get());
    assertEquals(0, count.get());
  }

  @Test
  void acceptsNativeTextInputAndBoundsIt() {
    List<List<String>> values = new ArrayList<>();
    var closed = new AtomicInteger();
    var form =
        codec.input(
            "命名",
            List.of(new BedrockFormCodec.Input("名前", "魔術名", "元の名前")),
            values::add,
            closed::incrementAndGet);
    answer(form, "[\"星の魔術\"]");
    assertEquals(List.of("星の魔術"), values.getFirst());
    answer(form, "[\"" + "a".repeat(4097) + "\"]");
    assertEquals(1, values.size());
    assertEquals(1, closed.get());
  }

  @Test
  void workbenchPreservesEveryNativeButtonIndex() {
    var buttons = new ArrayList<BedrockFormCodec.Button>();
    for(int i=0;i<BedrockCircuitWorkspace.BUTTONS;i++)buttons.add(new BedrockFormCodec.Button("node/action "+i));
    for(int index=0;index<BedrockCircuitWorkspace.BUTTONS;index++){
      if(index==BedrockCircuitWorkspace.WIRES||index==BedrockCircuitWorkspace.INSPECTOR)continue;
      var result=new AtomicInteger(-1);
      var form=codec.simple(BedrockUiProtocol.workbenchTitle("炎弾",true),"ノード25 / 配線8",buttons,result::set,()->{});
      answer(form,Integer.toString(index));assertEquals(index,result.get());
    }
  }
}
