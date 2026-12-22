package com.practiceprod.problems.lab.search;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Realistic product catalogue for the search problems: brand + type + model + colour names and
 * readable descriptions. Fixed random seed, so every setup creates exactly the same products and
 * before/after numbers stay comparable. Brands are made up.
 *
 * <p>Words used only as synonyms or typos in E02 (mobile, couch, tshirt, headset, notebook...) never
 * appear in the text, so plain matching can't find them.
 */
public final class CatalogGenerator {

    public static final long SEED = 42;

    public record CatalogProduct(long id, String name, String brand, String category, String description,
                                 BigDecimal price, int salesCount) {}

    record Type(String name, String category, int minPrice, int maxPrice, String... features) {}

    static final List<Type> TYPES = List.of(
            new Type("Wireless Headphones", "Audio", 1500, 25000, "40 hours of battery life", "active noise cancellation", "soft memory-foam ear cushions", "a built-in microphone for calls"),
            new Type("Earbuds", "Audio", 800, 15000, "a pocket-size charging case", "a secure fit for workouts", "touch controls", "a low-latency gaming mode"),
            new Type("Bluetooth Speaker", "Audio", 1000, 20000, "deep bass", "a splash-proof body", "12 hours of playback", "stereo pairing of two speakers"),
            new Type("Smartphone", "Mobiles", 8000, 90000, "a 6.5-inch AMOLED display", "a 50 MP camera", "5G and dual SIM", "128 GB storage"),
            new Type("Phone Case", "Mobiles", 200, 2000, "shock-absorbing corners", "a slim matte finish", "a built-in stand", "raised edges around the camera"),
            new Type("Power Bank", "Mobiles", 700, 4000, "a 20000 mAh capacity", "fast charging", "two USB ports", "a compact body"),
            new Type("Laptop", "Computers", 30000, 150000, "a 14-inch full HD screen", "16 GB RAM and a 512 GB SSD", "a weight of only 1.3 kg", "a backlit keyboard"),
            new Type("Laptop Bag", "Computers", 700, 5000, "a padded 15.6-inch compartment", "water-resistant fabric", "a trolley strap", "organiser pockets"),
            new Type("Mechanical Keyboard", "Computers", 2000, 15000, "hot-swappable switches", "RGB backlight", "a compact 75% layout", "a detachable USB-C cable"),
            new Type("Wireless Mouse", "Computers", 400, 6000, "silent clicks", "an ergonomic shape", "adjustable DPI", "a year of battery life"),
            new Type("Monitor", "Computers", 7000, 45000, "a 27-inch IPS panel", "a 144 Hz refresh rate", "thin bezels", "a height-adjustable stand"),
            new Type("Smart TV", "TV & Home Theatre", 15000, 120000, "a 55-inch 4K panel", "built-in streaming apps", "Dolby Audio", "a voice remote"),
            new Type("Soundbar", "TV & Home Theatre", 5000, 60000, "a wireless subwoofer", "Dolby Atmos", "HDMI ARC", "a night mode"),
            new Type("Smartwatch", "Wearables", 1500, 40000, "heart-rate and SpO2 tracking", "a bright AMOLED dial", "Bluetooth calling", "7 days of battery life"),
            new Type("Fitness Band", "Wearables", 1000, 6000, "step and sleep tracking", "water resistance to 50 m", "a lightweight strap", "14 days of battery life"),
            new Type("T-Shirt", "Fashion", 300, 2500, "100% cotton", "a relaxed fit", "a crew neck", "colours that last wash after wash"),
            new Type("Jeans", "Fashion", 800, 5000, "a slim fit", "stretch denim", "a mid-rise waist", "a faded wash"),
            new Type("Hoodie", "Fashion", 700, 4000, "soft fleece", "a kangaroo pocket", "an adjustable hood", "ribbed cuffs"),
            new Type("Running Shoes", "Footwear", 1500, 15000, "a cushioned sole", "breathable mesh", "a light build for long runs", "a grippy outsole"),
            new Type("Sneakers", "Footwear", 1200, 12000, "a classic low-top look", "a padded collar", "comfort for everyday wear", "a durable rubber sole"),
            new Type("Sandals", "Footwear", 400, 3000, "adjustable straps", "a soft footbed", "a quick-dry build", "a slip-resistant sole"),
            new Type("Backpack", "Bags", 800, 6000, "a 30-litre capacity", "a padded back panel", "a rain cover", "a hidden anti-theft pocket"),
            new Type("Pressure Cooker", "Kitchen", 1000, 5000, "a 5-litre capacity", "gas and induction support", "a safety valve", "a stainless steel body"),
            new Type("Mixer Grinder", "Kitchen", 2000, 9000, "a 750 W motor", "three stainless steel jars", "overload protection", "wet and dry grinding"),
            new Type("Coffee Maker", "Kitchen", 2000, 20000, "6 cups per brew", "a keep-warm plate", "a reusable filter", "auto shut-off"),
            new Type("Water Bottle", "Kitchen", 300, 2500, "24 hours of cold drinks", "a leak-proof lid", "a stainless steel body", "a size that fits cup holders"),
            new Type("Sofa", "Furniture", 15000, 90000, "three seats", "removable covers", "a solid wood frame", "soft fabric upholstery"),
            new Type("Office Chair", "Furniture", 4000, 30000, "lumbar support", "adjustable armrests", "a breathable mesh back", "a reclining backrest"),
            new Type("Study Table", "Furniture", 3000, 20000, "a built-in bookshelf", "engineered wood", "a cable hole", "easy assembly"),
            new Type("Yoga Mat", "Sports", 400, 3000, "6 mm thickness", "a non-slip surface", "a carry strap", "eco-friendly TPE"),
            new Type("Cricket Bat", "Sports", 1000, 20000, "Kashmir willow", "a cane handle", "a thick edge", "a full-size blade"),
            new Type("Football", "Sports", 400, 3000, "size 5", "machine stitching", "grip on grass and turf", "a shape that holds"));

    static final List<String> BRANDS = List.of("Zentro", "Aurix", "Novalite", "Kairo", "Veltra", "Bluefin", "Orbis", "Trevo",
            "Lumio", "Sparx", "Nimbus", "Rangi", "Indus", "Mirai", "Kosmo", "Vayu", "Tarang", "Ekon", "Pristo", "Dhruv");
    static final List<String> MODELS = List.of("Pro", "Lite", "Max", "Ultra", "Classic", "Plus", "Air", "Neo", "Prime", "Sport");
    static final List<String> COLOURS = List.of("Black", "White", "Blue", "Red", "Grey", "Green", "Navy", "Beige");
    static final List<String> EXTRAS = List.of("Comes with a 1-year warranty.", "Free delivery across India.", "Easy 7-day returns.",
            "Cash on delivery available.", "Packed in plastic-free packaging.", "Rated highly by verified buyers.");

    private CatalogGenerator() {}

    /** same seed -> same products, in id order 1..size */
    public static void generate(int size, Consumer<CatalogProduct> sink) {
        Random r = new Random(SEED);
        for (long id = 1; id <= size; id++) {
            Type type = TYPES.get(r.nextInt(TYPES.size()));
            String brand = BRANDS.get(r.nextInt(BRANDS.size()));
            String model = MODELS.get(r.nextInt(MODELS.size()));
            String colour = COLOURS.get(r.nextInt(COLOURS.size()));
            List<String> features = new ArrayList<>(List.of(type.features()));
            Collections.shuffle(features, r);
            String name = brand + " " + type.name() + " " + model + ", " + colour;
            String description = "The " + brand + " " + type.name() + " " + model + " comes in " + colour.toLowerCase()
                    + ". Highlights: " + features.get(0) + ", " + features.get(1) + " and " + features.get(2) + ". "
                    + EXTRAS.get(r.nextInt(EXTRAS.size())) + " " + EXTRAS.get(r.nextInt(EXTRAS.size()));
            int steps = (type.maxPrice() - type.minPrice()) / 100;
            BigDecimal price = BigDecimal.valueOf(type.minPrice() + (long) r.nextInt(steps + 1) * 100 - 1).setScale(2);
            int sales = (int) (Math.pow(r.nextDouble(), 6) * 20_000);
            sink.accept(new CatalogProduct(id, name, brand, type.category(), description, price, sales));
        }
    }
}
