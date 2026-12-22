--liquibase formatted sql

--changeset akseleu:003-storefront
ALTER TABLE bouquets
    ADD COLUMN composition VARCHAR(300) NOT NULL DEFAULT '',
    ADD COLUMN occasions   VARCHAR(100) NOT NULL DEFAULT '',
    -- Копия для «Теста 8 Марта»: в каталоге не видна
    ADD COLUMN lab         BOOLEAN      NOT NULL DEFAULT false;

UPDATE bouquets b SET composition = v.composition, occasions = v.occasions
FROM (VALUES
    ('red-roses', '25 красных роз, атласная лента', 'ROMANCE,BIRTHDAY'),
    ('white-roses', '15 белых роз, зелень', 'BIRTHDAY,JUST_BECAUSE'),
    ('blush-roses', 'Пудровые розы, эвкалипт', 'ROMANCE,BIRTHDAY'),
    ('pink-peonies', 'Розовые пионы, зелень', 'ROMANCE,BIRTHDAY,MARCH_8'),
    ('coral-peonies', 'Коралловые пионы', 'ROMANCE,MARCH_8'),
    ('white-peonies', 'Белые пионы, крафтовая бумага', 'BIRTHDAY,ROMANCE'),
    ('spring-tulips', '51 тюльпан', 'MARCH_8,BIRTHDAY'),
    ('purple-tulips', '25 фиолетовых тюльпанов', 'MARCH_8,JUST_BECAUSE'),
    ('yellow-tulips', '25 жёлтых тюльпанов', 'MARCH_8,JUST_BECAUSE'),
    ('meadow-mix', 'Полевые цветы и травы', 'JUST_BECAUSE,BIRTHDAY'),
    ('garden-mix', 'Розы, ранункулюсы, маттиола', 'BIRTHDAY,ROMANCE'),
    ('orchid-dream', 'Орхидеи, ваза', 'BIRTHDAY,JUST_BECAUSE')
) AS v(slug, composition, occasions)
WHERE b.slug = v.slug;
