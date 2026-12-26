package net.monacraft.spellforge.paper;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * Optional public Cumulus API adapter. Uses Floodgate's class loader, never bundles a second API.
 */
final class BedrockFormCodec {
  record Button(String text, String image) {
    Button(String text) {
      this(text, "");
    }
  }

  record Input(String label, String hint, String value) {}

  private final Class<?> simple, custom, imageType;

  BedrockFormCodec(ClassLoader loader) throws ClassNotFoundException {
    simple = Class.forName("org.geysermc.cumulus.form.SimpleForm", true, loader);
    custom = Class.forName("org.geysermc.cumulus.form.CustomForm", true, loader);
    imageType = Class.forName("org.geysermc.cumulus.util.FormImage$Type", true, loader);
  }

  Object simple(
      String title, String text, List<Button> buttons, Consumer<Integer> answer, Runnable closed) {
    if (buttons.isEmpty() || buttons.size() > 64)
      throw new IllegalArgumentException("Invalid form size");
    Object builder = call(simple, "builder");
    call(builder, "title", title);
    call(builder, "content", text);
    for (var button : buttons) {
      if (button.image().isEmpty()) call(builder, "button", button.text());
      else {
        Object path =
            Arrays.stream(imageType.getEnumConstants())
                .filter(v -> v.toString().equals("PATH"))
                .findFirst()
                .orElseThrow();
        call(builder, "button", button.text(), path, button.image());
      }
    }
    call(
        builder,
        "validResultHandler",
        (Consumer<Object>)
            response -> {
              int index = ((Number) call(response, "clickedButtonId")).intValue();
              if (index >= 0 && index < buttons.size()) answer.accept(index);
              else closed.run();
            });
    call(builder, "closedOrInvalidResultHandler", closed);
    return call(builder, "build");
  }

  Object input(String title, List<Input> fields, Consumer<List<String>> answer, Runnable closed) {
    if (fields.isEmpty() || fields.size() > 8)
      throw new IllegalArgumentException("Invalid input form size");
    Object builder = call(custom, "builder");
    call(builder, "title", title);
    for (var field : fields) call(builder, "input", field.label(), field.hint(), field.value());
    call(
        builder,
        "validResultHandler",
        (Consumer<Object>)
            response -> {
              List<String> values = new ArrayList<>();
              for (int i = 0; i < fields.size(); i++) {
                String value = (String) call(response, "asInput", i);
                if (value == null || value.length() > 4096) {
                  closed.run();
                  return;
                }
                values.add(value);
              }
              answer.accept(List.copyOf(values));
            });
    call(builder, "closedOrInvalidResultHandler", closed);
    return call(builder, "build");
  }

  static Object call(Object target, String name, Object... args) {
    Class<?> type = target instanceof Class<?> c ? c : target.getClass();
    for (Method method : type.getMethods()) {
      if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
      Class<?>[] parameters = method.getParameterTypes();
      boolean matches = true;
      for (int i = 0; i < args.length; i++) {
        Class<?> p = parameters[i];
        if (p == int.class) p = Integer.class;
        if (p == boolean.class) p = Boolean.class;
        if (p == float.class) p = Float.class;
        if (args[i] != null && !p.isInstance(args[i])) {
          matches = false;
          break;
        }
      }
      if (!matches) continue;
      try {
        method.trySetAccessible();
        return method.invoke(target instanceof Class<?> ? null : target, args);
      } catch (InvocationTargetException error) {
        throw new IllegalStateException("Bedrock API failed: " + name, error.getCause());
      } catch (ReflectiveOperationException error) {
        throw new IllegalStateException("Bedrock API unavailable: " + name, error);
      }
    }
    throw new IllegalStateException("Missing Bedrock API: " + type.getName() + "." + name);
  }
}
