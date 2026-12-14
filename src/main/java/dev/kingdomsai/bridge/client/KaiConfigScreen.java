package dev.kingdomsai.bridge.client;

import dev.kingdomsai.bridge.config.ConfigEditor;
import dev.kingdomsai.bridge.config.ConfigHolder;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

/**
 * Thin view over ConfigEditor (all logic and persistence live there and are unit-tested). Widget/Screen names are
 * UNVERIFIED against 1.21.11 Yarn until the Gradle build runs; the workflow retries without this screen if it fails to compile.
 */
public final class KaiConfigScreen extends Screen {
    private final Screen parent;
    private final ConfigEditor ed = new ConfigEditor(ConfigHolder.get());
    private TextFieldWidget key, endpoint, model;
    private ButtonWidget showBtn, chatBtn, debugBtn, cancelBtn;
    private volatile String status = "";
    private volatile int statusColor = 0xFFCCCCCC;

    public KaiConfigScreen(Screen parent) {
        super(Text.literal("Kingdoms AI Bridge"));
        this.parent = parent;
    }

    public String status() { return status; }

    private void say(String text, int color) { status = text; statusColor = color; }
    private String showLabel() { return ed.showKey ? "Hide" : "Show"; }
    private String chatLabel() { return "Chat commands: " + (ed.chatCommands ? "ON" : "OFF"); }
    private String debugLabel() { return "Debug mode: " + (ed.debug ? "ON" : "OFF"); }

    @Override
    protected void init() {
        int left = this.width / 2 - 150, w = 300;

        key = new TextFieldWidget(this.textRenderer, left, 52, w - 80, 20, Text.literal("OpenRouter API key"));
        key.setMaxLength(512);
        key.setText(ed.apiKey);
        key.setChangedListener(s -> ed.apiKey = s);
        key.setRenderTextProvider((s, offset) -> OrderedText.styledForwardsVisitedString(ed.shown(s), Style.EMPTY));
        this.addDrawableChild(key);

        showBtn = ButtonWidget.builder(Text.literal(showLabel()), b -> { ed.toggleShow(); b.setMessage(Text.literal(showLabel())); })
                .dimensions(left + w - 76, 52, 76, 20).build();
        this.addDrawableChild(showBtn);

        endpoint = new TextFieldWidget(this.textRenderer, left, 92, w, 20, Text.literal("API endpoint"));
        endpoint.setMaxLength(300);
        endpoint.setText(ed.endpoint);
        endpoint.setChangedListener(s -> ed.endpoint = s);
        this.addDrawableChild(endpoint);

        model = new TextFieldWidget(this.textRenderer, left, 132, w, 20, Text.literal("Model name"));
        model.setMaxLength(200);
        model.setText(ed.model);
        model.setChangedListener(s -> ed.model = s);
        this.addDrawableChild(model);

        chatBtn = ButtonWidget.builder(Text.literal(chatLabel()), b -> { ed.chatCommands = !ed.chatCommands; b.setMessage(Text.literal(chatLabel())); })
                .dimensions(left, 162, 147, 20).build();
        this.addDrawableChild(chatBtn);
        debugBtn = ButtonWidget.builder(Text.literal(debugLabel()), b -> { ed.debug = !ed.debug; b.setMessage(Text.literal(debugLabel())); })
                .dimensions(left + 153, 162, 147, 20).build();
        this.addDrawableChild(debugBtn);

        this.addDrawableChild(ButtonWidget.builder(Text.literal("Test API connection"), b -> {
            String bad = ed.validate();
            if (bad != null) { say(bad, 0xFFFF6060); return; }
            say("Testing...", 0xFFCCCCCC);
            ed.test().whenComplete((msg, err) -> {
                if (err != null) say("FAILED: " + err.getClass().getSimpleName(), 0xFFFF6060);
                else say(msg, msg.startsWith("OK") ? 0xFF60FF60 : 0xFFFF6060);
            });
        }).dimensions(left, 192, 147, 20).build());

        this.addDrawableChild(ButtonWidget.builder(Text.literal("Save"), b -> {
            String r = ed.save();
            say(r, r.startsWith("Saved") ? 0xFF60FF60 : 0xFFFF6060);
            if (r.startsWith("Saved")) cancelBtn.setMessage(Text.literal("Close"));
        }).dimensions(left + 153, 192, 147, 20).build());

        // Cancel discards unsaved edits and returns to the Mods list. (Saved values were already applied live.)
        cancelBtn = ButtonWidget.builder(Text.literal("Cancel"), b -> this.close())
                .dimensions(this.width / 2 - 100, this.height - 30, 200, 20).build();
        this.addDrawableChild(cancelBtn);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int left = this.width / 2 - 150;
        ctx.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 20, 0xFFFFFFFF);
        ctx.drawTextWithShadow(this.textRenderer, Text.literal("OpenRouter API key"), left, 40, 0xFFA0A0A0);
        ctx.drawTextWithShadow(this.textRenderer, Text.literal("API endpoint"), left, 80, 0xFFA0A0A0);
        ctx.drawTextWithShadow(this.textRenderer, Text.literal("Model name"), left, 120, 0xFFA0A0A0);
        ctx.drawCenteredTextWithShadow(this.textRenderer, Text.literal(status), this.width / 2, 222, statusColor);
        if (ConfigEditor.envOverride())
            ctx.drawCenteredTextWithShadow(this.textRenderer, Text.literal("OPENROUTER_API_KEY is set in the environment and overrides the key above."), this.width / 2, 238, 0xFFFFD060);
    }

    @Override
    public void close() {
        if (this.client != null) this.client.setScreen(parent);
    }
}
