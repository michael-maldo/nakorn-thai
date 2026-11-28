ALTER TABLE restaurant_order
    ADD COLUMN base_total_minor BIGINT,
    ADD COLUMN holiday_definition_id UUID,
    ADD COLUMN holiday_name VARCHAR(120),
    ADD COLUMN holiday_surcharge_percentage NUMERIC(5,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN holiday_surcharge_minor BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN holiday_applicable_date DATE;

UPDATE restaurant_order SET base_total_minor = total_minor;
ALTER TABLE restaurant_order ALTER COLUMN base_total_minor SET NOT NULL;

-- Existing direct inserts which omit the new base retain their original zero-surcharge meaning.
CREATE FUNCTION restaurant_order_default_base_total() RETURNS TRIGGER AS $$
BEGIN
    IF NEW.base_total_minor IS NULL THEN
        NEW.base_total_minor := NEW.total_minor;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER restaurant_order_default_base_total
    BEFORE INSERT ON restaurant_order
    FOR EACH ROW EXECUTE FUNCTION restaurant_order_default_base_total();

ALTER TABLE restaurant_order
    ADD CONSTRAINT order_surcharge_amounts CHECK (
        base_total_minor >= 0 AND holiday_surcharge_minor >= 0
        AND total_minor >= holiday_surcharge_minor
        AND base_total_minor = total_minor - holiday_surcharge_minor),
    ADD CONSTRAINT order_surcharge_rate CHECK (
        holiday_surcharge_percentage BETWEEN 0.00 AND 100.00),
    ADD CONSTRAINT order_surcharge_identity CHECK (
        (holiday_surcharge_percentage = 0 AND holiday_surcharge_minor = 0
            AND holiday_definition_id IS NULL AND holiday_name IS NULL)
        OR (holiday_surcharge_percentage > 0 AND holiday_definition_id IS NOT NULL
            AND holiday_name IS NOT NULL AND btrim(holiday_name) <> ''
            AND holiday_applicable_date IS NOT NULL));
