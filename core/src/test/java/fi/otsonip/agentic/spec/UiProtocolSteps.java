package fi.otsonip.agentic.spec;

import fi.otsonip.agentic.core.protocol.UiProtocol.Component;
import fi.otsonip.agentic.core.protocol.UiProtocol.Op;
import fi.otsonip.agentic.core.protocol.UiProtocol.Patch;
import fi.otsonip.agentic.core.protocol.UiProtocol.Surface;
import fi.otsonip.agentic.core.registry.ComponentRegistry;
import fi.otsonip.agentic.core.registry.UiValidator;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class UiProtocolSteps {

    private final ComponentRegistry registry = ComponentRegistry.standard();
    private final UiValidator validator = new UiValidator(registry);

    private Surface surface;
    private Surface patched;
    private UiValidator.Result result;

    private static Surface of(Component... components) {
        Map<String, Component> map = new LinkedHashMap<>();
        for (Component c : components) {
            map.put(c.id(), c);
        }
        return new Surface("1.0", "s", components[0].id(), map);
    }

    @Given("the component library is available")
    public void libraryAvailable() {
        assertTrue(registry.ids().size() >= 30, "library too small: " + registry.ids().size());
        assertTrue(registry.ids().contains("Scene3D"));
    }

    @When("the agent renders a card with a text child")
    public void cardWithText() {
        surface = of(
                new Component("card", "Card", Map.of("title", "T"), List.of("t")),
                new Component("t", "Text", Map.of("value", "hi"), List.of()));
        result = validator.validate(surface);
    }

    @Then("the surface is valid")
    public void surfaceValid() {
        assertTrue(result.ok(), result.message());
    }

    @When("the agent renders a component of type {string}")
    public void rendersType(String type) {
        surface = of(new Component("x", type, Map.of(), List.of()));
        result = validator.validate(surface);
    }

    @When("the agent renders a card whose child does not exist")
    public void danglingChild() {
        surface = of(new Component("card", "Card", Map.of(), List.of("ghost")));
        result = validator.validate(surface);
    }

    @When("two cards are each other's child")
    public void cycle() {
        surface = of(
                new Component("a", "Card", Map.of(), List.of("b")),
                new Component("b", "Card", Map.of(), List.of("a")));
        result = validator.validate(surface);
    }

    @When("the agent renders a slider without bounds")
    public void sliderWithoutBounds() {
        surface = of(new Component("sl", "Slider", Map.of("name", "x"), List.of()));
        result = validator.validate(surface);
    }

    @When("the agent renders a text with a child")
    public void textWithChild() {
        surface = of(
                new Component("t", "Text", Map.of("value", "hi"), List.of("u")),
                new Component("u", "Text", Map.of("value", "there"), List.of()));
        result = validator.validate(surface);
    }

    @Then("the surface is invalid")
    public void surfaceInvalid() {
        assertFalse(result.ok(), "expected the surface to be rejected, but it was accepted");
    }

    @Then("the surface is invalid and the error mentions {string}")
    public void invalidMentions(String needle) {
        assertFalse(result.ok(), "expected the surface to be rejected, but it was accepted");
        assertTrue(result.message().contains(needle),
                "expected the error to mention '" + needle + "', got: " + result.message());
    }

    @Given("a surface with one text component")
    public void surfaceWithText() {
        surface = of(
                new Component("root", "Card", Map.of(), List.of("t")),
                new Component("t", "Text", Map.of("value", "before"), List.of()));
        assertTrue(validator.validate(surface).ok());
    }

    @When("the agent patches the text value to {string}")
    public void patchValue(String value) {
        patched = surface.apply(new Patch("s", List.of(
                new Op("set_props", "t", null, Map.of("value", value), null))));
    }

    @Then("the original surface still holds {string}")
    public void originalHolds(String expected) {
        assertEquals(expected, surface.components().get("t").props().get("value"));
    }

    @Then("the patched surface holds {string}")
    public void patchedHolds(String expected) {
        assertEquals(expected, patched.components().get("t").props().get("value"));
        assertTrue(validator.validate(patched).ok());
    }
}
