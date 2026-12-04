import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Scanner;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cifra autores de reportes anónimos igual que AutorProtegido del servidor (AES-GCM, llave = SHA-256 de
 * REPORTES_LLAVE_AUTOR). Lee un UUID por línea y escribe el cifrado en hexadecimal. Lo usa sembrar_demo.py.
 *
 *   REPORTES_LLAVE_AUTOR=... java CifrarAutor.java < uuids.txt
 */
public class CifrarAutor {
    public static void main(String[] args) throws Exception {
        String llave = System.getenv("REPORTES_LLAVE_AUTOR");
        if (llave == null || llave.isEmpty()) throw new IllegalStateException("Falta REPORTES_LLAVE_AUTOR");
        SecretKeySpec clave = new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(llave.getBytes()), "AES");
        SecureRandom azar = new SecureRandom();
        Scanner entrada = new Scanner(System.in);
        while (entrada.hasNextLine()) {
            String linea = entrada.nextLine().trim();
            if (linea.isEmpty()) continue;
            UUID id = UUID.fromString(linea);
            byte[] iv = new byte[12];
            azar.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, clave, new GCMParameterSpec(128, iv));
            byte[] datos = ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
            byte[] cifrado = c.doFinal(datos);
            byte[] todo = new byte[iv.length + cifrado.length];
            System.arraycopy(iv, 0, todo, 0, iv.length);
            System.arraycopy(cifrado, 0, todo, iv.length, cifrado.length);
            System.out.println(HexFormat.of().formatHex(todo));
        }
    }
}
