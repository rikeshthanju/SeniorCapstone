-- Keep the original categories in their current dropdown order.
CREATE TABLE inventory_category (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name text NOT NULL UNIQUE CHECK (name = btrim(name) AND length(name) BETWEEN 1 AND 100)
);
CREATE UNIQUE INDEX inventory_category_name_ci ON inventory_category (lower(name));
INSERT INTO inventory_category (name) VALUES ('Sports'), ('Music'), ('Arts'), ('Clubs');

-- Catalog items can now use any saved category.
ALTER TABLE catalog_item
    DROP CONSTRAINT catalog_item_category_check,
    ADD CONSTRAINT catalog_item_category_fk FOREIGN KEY (category) REFERENCES inventory_category(name);
