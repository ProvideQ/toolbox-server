package edu.kit.provideq.toolbox.meta.setting;

import static org.junit.jupiter.api.Assertions.assertEquals;

import edu.kit.provideq.toolbox.meta.setting.basic.IntegerSetting;
import edu.kit.provideq.toolbox.meta.setting.basic.SelectSetting;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that settings submitted with a problem decode with the server's (Jackson 3) mapper.
 */
class SolverSettingDeserializerTest {
  private final JsonMapper mapper = JsonMapper.builder().build();

  @Test
  void decodesIntegerSetting() {
    var setting = mapper.readValue("""
        {"name": "Seed", "type": "INTEGER", "description": "", "required": false,
         "min": 0, "max": 100, "value": 7}
        """, SolverSetting.class);

    assertEquals(7, ((IntegerSetting) setting).getValue());
  }

  @Test
  void decodesSelectSetting() {
    var setting = mapper.readValue("""
        {"name": "Method", "type": "SELECT", "description": "", "required": true,
         "options": ["sim", "qpu"], "selectedOption": "qpu"}
        """, SolverSetting.class);

    assertEquals("qpu", ((SelectSetting<?>) setting).getSelectedOption());
  }
}
