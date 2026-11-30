package com.blockfinder.client.gui;

import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.function.Consumer;
import java.util.function.DoubleFunction;

/**
 * Vanilla-looking slider that works in real units instead of the raw 0..1 value.
 *
 * <p>Everything is null-guarded because {@code AbstractSliderButton} calls {@link #updateMessage()}
 * from its constructor, before our own fields exist.</p>
 */
public class SettingSlider extends AbstractSliderButton {

    private final double min;
    private final double max;
    private final double step;

    @Nullable
    private Consumer<Double> onChange;
    @Nullable
    private DoubleFunction<Component> formatter;

    public SettingSlider(int x, int y, int width, int height, double min, double max, double step, double value) {
        super(x, y, width, height, Component.empty(), 0.0);
        this.min = min;
        this.max = max;
        this.step = step;
        this.setRealValue(value);
    }

    public SettingSlider formatter(DoubleFunction<Component> formatter) {
        this.formatter = formatter;
        this.updateMessage();
        return this;
    }

    public SettingSlider onChanged(Consumer<Double> onChange) {
        this.onChange = onChange;
        return this;
    }

    public double value() {
        return this.realValue();
    }

    public void setRealValue(double value) {
        double clamped = Math.max(this.min, Math.min(this.max, value));
        double ratio = this.max > this.min ? (clamped - this.min) / (this.max - this.min) : 0.0;
        this.value = ratio;
        this.updateMessage();
    }

    private double realValue() {
        double raw = this.min + this.value * (this.max - this.min);
        if (this.step > 0) {
            raw = Math.round(raw / this.step) * this.step;
        }
        return Math.max(this.min, Math.min(this.max, raw));
    }

    @Override
    protected void updateMessage() {
        if (this.formatter == null) {
            this.setMessage(Component.empty());
            return;
        }
        this.setMessage(this.formatter.apply(this.realValue()));
    }

    @Override
    protected void applyValue() {
        if (this.onChange == null) {
            return;
        }
        this.onChange.accept(this.realValue());
    }
}
