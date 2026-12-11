package com.pdftools.ofd;

import java.nio.file.Files;
import java.nio.file.Path;
import org.ofdrw.converter.ConvertHelper;

/** Minimal headless CLI wrapper invoking Apache-2.0 OFDRW to convert OFD -> PDF. */
public final class OfdToPdfCli {
  public static void main(String[] args) throws Exception {
    if (args.length != 2) {
      System.err.println("Usage: java -jar ofdrw-cli.jar <input.ofd> <output.pdf>");
      System.exit(2);
    }
    Path src = Path.of(args[0]).toAbsolutePath().normalize();
    Path dst = Path.of(args[1]).toAbsolutePath().normalize();
    if (!Files.isRegularFile(src)) {
      System.err.println("Input file missing.");
      System.exit(3);
    }
    ConvertHelper.toPdf(src, dst);
    if (!Files.isRegularFile(dst) || Files.size(dst) == 0L) {
      System.err.println("Empty PDF output.");
      System.exit(4);
    }
  }
}
