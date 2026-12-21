using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text.Json;

sealed record Pairing(byte[] Certificate, string Token)
{
    static string FileName(string? sandbox) => Path.Combine(sandbox ?? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Linza"), "identity.bin");
    public static void Reset(string? sandbox) => File.Delete(FileName(sandbox));
    public X509Certificate2 Open() => X509CertificateLoader.LoadPkcs12(Certificate, null, X509KeyStorageFlags.Exportable);
    public static Pairing Load(string? sandbox)
    {
        string path = FileName(sandbox);
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        if (File.Exists(path))
        {
            var data = ProtectedData.Unprotect(File.ReadAllBytes(path), null, DataProtectionScope.CurrentUser);
            var prior = JsonSerializer.Deserialize<Pairing>(data) ?? throw new InvalidDataException();
            using var existing = prior.Open();
            if (existing.NotAfter > DateTime.Now.AddDays(1)) return prior;
        }
        using var key = ECDsa.Create(ECCurve.NamedCurves.nistP256);
        var request = new CertificateRequest("CN=Linza", key, HashAlgorithmName.SHA256);
        using var generated = request.CreateSelfSigned(DateTimeOffset.UtcNow.AddMinutes(-2), DateTimeOffset.UtcNow.AddYears(2));
        var pairing = new Pairing(generated.Export(X509ContentType.Pfx), Convert.ToHexString(RandomNumberGenerator.GetBytes(32)));
        var encrypted = ProtectedData.Protect(JsonSerializer.SerializeToUtf8Bytes(pairing), null, DataProtectionScope.CurrentUser);
        File.WriteAllBytes(path + ".new", encrypted);
        File.Move(path + ".new", path, true);
        return pairing;
    }
}
