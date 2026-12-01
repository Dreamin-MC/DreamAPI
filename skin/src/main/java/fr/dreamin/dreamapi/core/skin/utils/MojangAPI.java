package fr.dreamin.dreamapi.core.skin.utils;

import com.google.gson.JsonParser;
import fr.dreamin.dreamapi.api.skin.model.SkinProperty;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MojangAPI {

  private static final String PROFILE_API_URL = "https://sessionserver.mojang.com/session/minecraft/profile/";
  private static final String UUID_API_URL = "https://api.mojang.com/users/profiles/minecraft/";

  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
    .connectTimeout(TIMEOUT)
    .build();

  private MojangAPI() { }

  public static @Nullable String getPlayerName(final @NotNull String uuid) {
    try {
      final var request = HttpRequest.newBuilder()
        .uri(URI.create(PROFILE_API_URL + uuid))
        .timeout(TIMEOUT)
        .GET()
        .build();

      final var response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200 || response.body().isBlank())
        return null;

      final var json = JsonParser.parseString(response.body()).getAsJsonObject();
      if (!json.has("name"))
        return null;

      return json.get("name").getAsString();
    } catch (IOException | InterruptedException e) {
      return null;
    }
  }

  public static @Nullable String getUUID(final @NotNull String playerName) {
    try {
      final var request = HttpRequest.newBuilder()
        .uri(URI.create(UUID_API_URL + playerName))
        .timeout(TIMEOUT)
        .GET()
        .build();

      final var response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200 || response.body().isBlank())
        return null;

      final var json = JsonParser.parseString(response.body()).getAsJsonObject();
      if (!json.has("id"))
        return null;

      return json.get("id").getAsString();
    } catch (IOException | InterruptedException e) {
      return null;
    }
  }

  public static @Nullable SkinProperty getSkinProperty(final @NotNull String uuid) throws Exception {
    final var request = HttpRequest.newBuilder()
      .uri(URI.create(PROFILE_API_URL + uuid + "?unsigned=false"))
      .timeout(TIMEOUT)
      .GET()
      .build();

    final var response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() != 200 || response.body().isBlank())
      throw new IOException("Empty or non-200 response from Mojang: HTTP " + response.statusCode());

    final var json = JsonParser.parseString(response.body()).getAsJsonObject();
    if (json.has("properties")) {
      final var properties = json.getAsJsonArray("properties");
      for (var i = 0; i < properties.size(); i++) {
        final var property = properties.get(i).getAsJsonObject();
        if ("textures".equals(property.get("name").getAsString())) {
          final var value = property.get("value").getAsString();
          final var signature = property.has("signature") ? property.get("signature").getAsString() : null;
          return new SkinProperty("textures", value, signature);
        }
      }
    }

    throw new IOException("No textures found in Mojang response for UUID: " + uuid);
  }

  public static @Nullable SkinProperty getSkinPropertyByName(final @NotNull String playerName) throws Exception {
    final var uuid = getUUID(playerName);
    if (uuid == null)
      throw new IOException("Cannot fetch UUID for player: " + playerName);
    return getSkinProperty(uuid);
  }

  public static @NotNull List<SkinProperty> getSkinProperties(final @NotNull String uuid) throws Exception {
    final var list = new ArrayList<SkinProperty>();

    final var request = HttpRequest.newBuilder()
      .uri(URI.create(PROFILE_API_URL + uuid + "?unsigned=false"))
      .timeout(TIMEOUT)
      .GET()
      .build();

    final var response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() != 200 || response.body().isBlank())
      return Collections.emptyList();

    final var json = JsonParser.parseString(response.body()).getAsJsonObject();
    if (json.has("properties")) {
      for (final var el : json.getAsJsonArray("properties")) {
        final var prop = el.getAsJsonObject();
        final var name = prop.get("name").getAsString();
        final var value = prop.get("value").getAsString();
        final var signature = prop.has("signature") ? prop.get("signature").getAsString() : null;
        list.add(new SkinProperty(name, value, signature));
      }
    }

    return list;
  }

  public static @Nullable String getSkinBase64(final @NotNull String uuid) throws Exception {
    final var request = HttpRequest.newBuilder()
      .uri(URI.create(PROFILE_API_URL + uuid))
      .timeout(TIMEOUT)
      .GET()
      .build();

    final var response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() != 200 || response.body().isBlank())
      throw new IOException("Response from server is empty or non-200: HTTP " + response.statusCode());

    final var json = JsonParser.parseString(response.body()).getAsJsonObject();
    if (json.has("properties")) {
      final var properties = json.getAsJsonArray("properties");
      for (var i = 0; i < properties.size(); i++) {
        final var property = properties.get(i).getAsJsonObject();
        if ("textures".equals(property.get("name").getAsString()))
          return property.get("value").getAsString();
      }
    }

    throw new IOException("Cannot find 'textures' value for UUID: " + uuid);
  }

}
