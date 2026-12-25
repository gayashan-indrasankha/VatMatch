package lk.vatmatch.demo.generator;

/** An invoice is its supplier and its number. */
public record InvoiceKey(String supplierTin, String number) {}
