ALTER TABLE restaurant_order
    ADD COLUMN combo_lines jsonb NOT NULL DEFAULT '[]'::jsonb,
    ADD CONSTRAINT restaurant_order_combo_lines_array
        CHECK (jsonb_typeof(combo_lines) = 'array' AND jsonb_array_length(combo_lines) <= 30);
