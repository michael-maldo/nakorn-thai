CREATE TABLE combo_meal (
    id uuid PRIMARY KEY,
    name varchar(120) NOT NULL CHECK (length(btrim(name)) > 0),
    description varchar(1000) NOT NULL DEFAULT '',
    image_id uuid REFERENCES menu_item_image(id) ON DELETE SET NULL,
    override_price_minor bigint CHECK (override_price_minor > 0),
    active boolean NOT NULL,
    display_order integer NOT NULL CHECK (display_order BETWEEN 0 AND 9999),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    version bigint NOT NULL DEFAULT 0 CHECK (version >= 0)
);

CREATE INDEX combo_meal_display ON combo_meal(display_order, id);

ALTER TABLE menu_item_variation ADD CONSTRAINT combo_variation_item_key UNIQUE (id, menu_item_id);

CREATE TABLE combo_meal_component (
    id uuid PRIMARY KEY,
    combo_id uuid NOT NULL REFERENCES combo_meal(id) ON DELETE CASCADE,
    menu_item_id uuid NOT NULL,
    variation_id uuid NOT NULL,
    collection_id uuid NOT NULL,
    quantity integer NOT NULL CHECK (quantity BETWEEN 1 AND 20),
    display_order integer NOT NULL CHECK (display_order BETWEEN 0 AND 29),
    UNIQUE (combo_id, display_order),
    UNIQUE (id, menu_item_id),
    CONSTRAINT combo_component_variation_fk FOREIGN KEY (variation_id, menu_item_id)
        REFERENCES menu_item_variation(id, menu_item_id),
    CONSTRAINT combo_component_membership_fk FOREIGN KEY (collection_id, menu_item_id)
        REFERENCES menu_collection_item(collection_id, menu_item_id)
);

CREATE INDEX combo_component_variation ON combo_meal_component(variation_id, menu_item_id);
CREATE INDEX combo_component_membership ON combo_meal_component(collection_id, menu_item_id);

CREATE TABLE combo_meal_component_option (
    component_id uuid NOT NULL,
    menu_item_id uuid NOT NULL,
    option_group_id uuid NOT NULL,
    option_id uuid NOT NULL,
    quantity integer NOT NULL CHECK (quantity BETWEEN 1 AND 20),
    PRIMARY KEY (component_id, option_id),
    FOREIGN KEY (component_id, menu_item_id) REFERENCES combo_meal_component(id, menu_item_id) ON DELETE CASCADE,
    CONSTRAINT combo_component_choice_fk FOREIGN KEY (menu_item_id, option_group_id, option_id)
        REFERENCES menu_item_option_price(menu_item_id, option_group_id, option_id)
        DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX combo_component_choice ON combo_meal_component_option(menu_item_id, option_group_id, option_id);
