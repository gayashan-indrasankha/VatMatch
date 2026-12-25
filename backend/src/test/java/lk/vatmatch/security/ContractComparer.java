package lk.vatmatch.security;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Compares what the server says about itself (springdoc's /v3/api-docs) with docs/api.yaml.
 *
 * <p>It looks at every operation that the server has: it must be in the contract, with the same
 * parameters (place and name), the same success status codes, and the same fields in the request
 * body and the success body (name, type and enum values, also inside other objects). The server's
 * description cannot say which error answers a filter gives, so error codes are checked by the
 * tests that cause them. {@code required} and descriptions are not compared, because the server
 * cannot know what is required.
 *
 * <p>It also looks the other way: an operation of the contract that the server lacks is a
 * difference, so a promise that nobody keeps cannot stay in docs/api.yaml.
 */
final class ContractComparer {

  private static final List<String> METHODS = List.of("get", "post", "put", "patch", "delete");

  private final Map<String, Object> contract;
  private final Map<String, Object> server;

  ContractComparer(Map<String, Object> contract, Map<String, Object> server) {
    this.contract = contract;
    this.server = server;
  }

  /** One sentence for each difference. An empty list means that the server keeps the promise. */
  List<String> differences() {
    List<String> found = new ArrayList<>();
    Map<String, Object> serverPaths = map(server.get("paths"));
    Map<String, Object> contractPaths = map(contract.get("paths"));
    for (var path : new TreeMap<>(serverPaths).entrySet()) {
      Map<String, Object> contractPath = map(contractPaths.get(path.getKey()));
      if (contractPath.isEmpty()) {
        found.add("The server has the path " + path.getKey() + ", the contract does not");
        continue;
      }
      for (String method : METHODS) {
        Map<String, Object> serverOperation = map(map(path.getValue()).get(method));
        if (serverOperation.isEmpty()) {
          continue;
        }
        Map<String, Object> contractOperation = map(contractPath.get(method));
        String name = method.toUpperCase() + " " + path.getKey();
        if (contractOperation.isEmpty()) {
          found.add("The server has " + name + ", the contract does not");
          continue;
        }
        compareOperation(
            name, serverOperation, map(path.getValue()), contractOperation, contractPath, found);
      }
    }
    for (var path : new TreeMap<>(contractPaths).entrySet()) {
      Map<String, Object> serverPath = map(serverPaths.get(path.getKey()));
      for (String method : METHODS) {
        if (!map(path.getValue()).containsKey(method)) {
          continue;
        }
        if (map(serverPath.get(method)).isEmpty()) {
          found.add(
              "The contract has "
                  + method.toUpperCase()
                  + " "
                  + path.getKey()
                  + ", the server does not");
        }
      }
    }
    return found;
  }

  private void compareOperation(
      String name,
      Map<String, Object> serverOperation,
      Map<String, Object> serverPath,
      Map<String, Object> contractOperation,
      Map<String, Object> contractPath,
      List<String> found) {
    var serverParameters = parameters(server, serverPath, serverOperation);
    var contractParameters = parameters(contract, contractPath, contractOperation);
    if (!serverParameters.equals(contractParameters)) {
      found.add(
          name
              + " has the parameters "
              + serverParameters
              + " on the server and "
              + contractParameters
              + " in the contract");
    }

    var serverCodes = successCodes(serverOperation);
    var contractCodes = successCodes(contractOperation);
    if (!serverCodes.equals(contractCodes)) {
      found.add(
          name
              + " answers with "
              + serverCodes
              + " on the server and "
              + contractCodes
              + " in the contract");
    }
    for (String code : serverCodes) {
      Object serverBody = body(server, map(map(serverOperation.get("responses")).get(code)));
      Object contractBody =
          body(contract, resolve(contract, map(map(contractOperation.get("responses")).get(code))));
      if (!String.valueOf(serverBody).equals(String.valueOf(contractBody))) {
        found.add(
            name
                + " "
                + code
                + " has the fields "
                + serverBody
                + " on the server and "
                + contractBody
                + " in the contract");
      }
    }

    Object serverRequest = body(server, map(serverOperation.get("requestBody")));
    Object contractRequest =
        body(contract, resolve(contract, map(contractOperation.get("requestBody"))));
    if (!String.valueOf(serverRequest).equals(String.valueOf(contractRequest))) {
      found.add(
          name
              + " takes the fields "
              + serverRequest
              + " on the server and "
              + contractRequest
              + " in the contract");
    }
  }

  private static TreeSet<String> parameters(
      Map<String, Object> document, Map<String, Object> path, Map<String, Object> operation) {
    TreeSet<String> names = new TreeSet<>();
    for (Map<String, Object> source : List.of(path, operation)) {
      Object list = source.get("parameters");
      if (list instanceof List<?> items) {
        for (Object item : items) {
          Map<String, Object> parameter = resolve(document, map(item));
          names.add(parameter.get("in") + ":" + parameter.get("name"));
        }
      }
    }
    return names;
  }

  private static TreeSet<String> successCodes(Map<String, Object> operation) {
    TreeSet<String> codes = new TreeSet<>();
    for (String code : map(operation.get("responses")).keySet()) {
      if (code.startsWith("2")) {
        codes.add(code);
      }
    }
    return codes;
  }

  /** The shape of the JSON body of a response or request, or "none". */
  private static Object body(Map<String, Object> document, Map<String, Object> holder) {
    Map<String, Object> content = map(resolve(document, holder).get("content"));
    for (var type : content.entrySet()) {
      if (type.getKey().contains("json")) {
        return shape(document, map(map(type.getValue()).get("schema")));
      }
    }
    return content.isEmpty() ? "none" : "other:" + new TreeSet<>(content.keySet());
  }

  /** The names, types and enum values of a schema, with every reference followed. */
  static Object shape(Map<String, Object> document, Map<String, Object> schema) {
    Map<String, Object> flat = flatten(document, schema);
    Object type = flat.get("type");
    if (type instanceof List<?> list) {
      type = list.stream().filter(t -> !"null".equals(t)).findFirst().orElse(null);
    }
    if (flat.get("enum") instanceof List<?> values) {
      return "enum" + new TreeSet<>(values.stream().map(String::valueOf).toList());
    }
    if (flat.containsKey("properties")) {
      Map<String, Object> fields = new TreeMap<>();
      for (var property : map(flat.get("properties")).entrySet()) {
        fields.put(property.getKey(), shape(document, map(property.getValue())));
      }
      return fields;
    }
    if ("array".equals(type)) {
      return "array of " + shape(document, map(flat.get("items")));
    }
    if ("integer".equals(type) || "number".equals(type)) {
      // The server may say int, the contract int64. Both are numbers for a screen.
      return "number";
    }
    return type == null ? "object" : String.valueOf(type);
  }

  /** Follows $ref and merges allOf, so that the schema has its own properties. */
  private static Map<String, Object> flatten(
      Map<String, Object> document, Map<String, Object> schema) {
    Map<String, Object> resolved = resolve(document, schema);
    // "Either this or null" is how the contract writes a value that can be missing.
    if (resolved.get("anyOf") instanceof List<?> options) {
      List<?> real = options.stream().filter(o -> !"null".equals(map(o).get("type"))).toList();
      if (real.size() == 1) {
        return flatten(document, map(real.get(0)));
      }
    }
    if (!(resolved.get("allOf") instanceof List<?> parts)) {
      return resolved;
    }
    Map<String, Object> merged = new LinkedHashMap<>(resolved);
    Map<String, Object> properties = new LinkedHashMap<>(map(resolved.get("properties")));
    for (Object part : parts) {
      Map<String, Object> flatPart = flatten(document, map(part));
      properties.putAll(map(flatPart.get("properties")));
      if (flatPart.containsKey("type")) {
        merged.put("type", flatPart.get("type"));
      }
    }
    merged.remove("allOf");
    if (!properties.isEmpty()) {
      merged.put("properties", properties);
    }
    return merged;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> resolve(
      Map<String, Object> document, Map<String, Object> node) {
    Map<String, Object> current = node;
    while (current.get("$ref") instanceof String ref) {
      Object target = document;
      for (String part : ref.substring(2).split("/")) {
        target = ((Map<String, Object>) target).get(part);
      }
      current = (Map<String, Object>) target;
    }
    return current;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> map(Object value) {
    return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
  }
}
