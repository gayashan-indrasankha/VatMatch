package lk.vatmatch.security;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.HexFormat;

/**
 * What the limits count as one network: the full IPv4 address, or the first 64 bits of an IPv6
 * address, which one subscriber usually has for itself.
 */
final class NetworkAddress {

  private NetworkAddress() {}

  /**
   * @param address the address of the request, as the web server gives it
   */
  static String networkOf(String address) {
    // Only a text with a colon is read, as an IPv6 address. Nothing else is ever looked up by name.
    if (address == null || address.indexOf(':') < 0) {
      return String.valueOf(address);
    }
    try {
      InetAddress parsed = InetAddress.getByName(address);
      if (parsed instanceof Inet6Address) {
        return HexFormat.of().formatHex(Arrays.copyOf(parsed.getAddress(), 8)) + "/64";
      }
      return parsed.getHostAddress();
    } catch (UnknownHostException notAnAddress) {
      return address;
    }
  }
}
