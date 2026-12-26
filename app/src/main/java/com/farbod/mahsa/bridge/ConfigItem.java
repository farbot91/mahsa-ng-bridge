package com.farbod.mahsa.bridge;

final class ConfigItem {
    final String url;
    final String alias;
    final String hash;

    ConfigItem(String url, String alias, String hash) {
        this.url = url;
        this.alias = alias;
        this.hash = hash;
    }
}
