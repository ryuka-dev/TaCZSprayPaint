package io.github.ryukadev.taczspray;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The advancements that put the recipes in the recipe book: one each, there exactly when its recipe is. */
class CraftingRecipesTest {
    private static final String RECIPES = "/data/taczspray/recipe/";
    private static final String ADVANCEMENTS = "/data/taczspray/advancement/recipes/tools/";
    private static final String CONDITIONS = "neoforge:conditions";

    private static JsonObject read(String path) throws Exception {
        try (InputStream in = CraftingRecipesTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void eachRecipeHasAnAdvancementUnderTheSameCondition() throws Exception {
        for (String name : CraftingRecipes.NAMES) {
            JsonArray condition = read(RECIPES + name + ".json").getAsJsonArray(CONDITIONS);
            assertEquals(name, condition.get(0).getAsJsonObject().get("item").getAsString());
            // without it, an advancement of a recipe switched off would be done for nothing
            assertEquals(condition, read(ADVANCEMENTS + name + ".json").getAsJsonArray(CONDITIONS), name);
        }
    }

    @Test
    void eachAdvancementGivesItsRecipeForAnyOneOfItsCriteria() throws Exception {
        for (String name : CraftingRecipes.NAMES) {
            JsonObject advancement = read(ADVANCEMENTS + name + ".json");
            JsonArray given = advancement.getAsJsonObject("rewards").getAsJsonArray("recipes");
            assertEquals(1, given.size(), name);
            assertEquals("taczspray:" + name, given.get(0).getAsString());
            JsonObject criteria = advancement.getAsJsonObject("criteria");
            assertTrue(criteria.has("has_gun"), name);
            assertEquals("taczspray:" + name, criteria.getAsJsonObject("has_the_recipe").getAsJsonObject("conditions")
                    .get("recipe").getAsString());
            JsonArray requirements = advancement.getAsJsonArray("requirements");
            assertEquals(1, requirements.size(), name + ": any one criterion is enough");
            Set<String> any = new HashSet<>();
            requirements.get(0).getAsJsonArray().forEach(c -> any.add(c.getAsString()));
            assertEquals(criteria.keySet(), any, name);
        }
    }
}
