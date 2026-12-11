package edu.kit.provideq.toolbox.meta.setting;

import edu.kit.provideq.toolbox.meta.setting.basic.BooleanSetting;
import edu.kit.provideq.toolbox.meta.setting.basic.DoubleSetting;
import edu.kit.provideq.toolbox.meta.setting.basic.IntegerSetting;
import edu.kit.provideq.toolbox.meta.setting.basic.SelectSetting;
import edu.kit.provideq.toolbox.meta.setting.basic.TextSetting;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ValueDeserializer;

public class SolverSettingDeserializer extends ValueDeserializer<SolverSetting> {
  @Override
  public SolverSetting deserialize(JsonParser jsonParser, DeserializationContext context) {
    JsonNode node = context.readTree(jsonParser);

    // Get type
    SolverSettingType type = SolverSettingType.valueOf(node.get("type").asString());

    var name = node.get("name").asString();
    var description = node.get("description").asString();
    var required = node.get("required").asBoolean();

    var solver = getSolverSetting(type, name, description, node, context);
    solver.setRequired(required);
    return solver;
  }

  private static SolverSetting getSolverSetting(
      SolverSettingType type, String name, String description, JsonNode node,
      DeserializationContext context) {
    // Create subclass based on the type
    switch (type) {
      case CHECKBOX -> {
        return new BooleanSetting(
            name,
            description,
            node.get("state").asBoolean());
      }
      case INTEGER -> {
        var min = node.get("min").asInt();
        var max = node.get("max").asInt();
        var value = node.get("value").asInt();
        if (value < min || value > max) {
          throw new IllegalArgumentException("Value must be between min and max");
        }

        return new IntegerSetting(
            name,
            description,
            min,
            max,
            value);
      }
      case DOUBLE -> {
        var min = node.get("min").asDouble();
        var max = node.get("max").asDouble();
        var value = node.get("value").asDouble();
        if (value < min || value > max) {
          throw new IllegalArgumentException("Value must be between min and max");
        }

        return new DoubleSetting(
            name,
            description,
            min,
            max,
            value);
      }
      case SELECT -> {
        List<String> options = new ArrayList<>();
        for (JsonNode optionNode : node.get("options")) {
          options.add(context.readTreeAsValue(optionNode, Object.class).toString());
        }
        return new SelectSetting<>(
            name,
            description,
            options,
            context.readTreeAsValue(node.get("selectedOption"), Object.class).toString(),
            Object::toString);
      }
      case TEXT -> {
        return new TextSetting(
            name,
            description,
            node.get("text").asString());
      }
      default -> throw new IllegalArgumentException("Invalid MetaSolverSettingType: " + type);
    }
  }
}
