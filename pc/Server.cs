using Microsoft.Extensions.Hosting;
using Microsoft.AspNetCore.Builder;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Http;
using Microsoft.Extensions.Logging;
using System.Net;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;

sealed class Server(Options options, string ip, Action<string> status, string? testDir = null)
{
    Pairing pairing = null!;
    public readonly string Pin = RandomNumberGenerator.GetInt32(100000000).ToString("D8");
    public string Hash = "";
    WebApplication? host;
    X509Certificate2? cert;
    // Single-flight server, session-only cache. Never store screen images.
    readonly Queue<(string key, Reply reply, DateTime created)> recent = new();
    readonly SemaphoreSlim gate = new(1, 1);
    readonly Queue<DateTime> attempts = new();
    readonly CancellationTokenSource stop = new();
    bool Allowed(string code)
    {
        lock (attempts)
        {
            while (attempts.Count > 0 && attempts.Peek() < DateTime.UtcNow.AddMinutes(-1)) attempts.Dequeue();
            if (attempts.Count >= 10) return false;
            if (code == Pin || CryptographicOperations.FixedTimeEquals(System.Text.Encoding.UTF8.GetBytes(code), System.Text.Encoding.UTF8.GetBytes(pairing.Token))) return true;
            attempts.Enqueue(DateTime.UtcNow); return false;
        }
    }
    public async Task Start()
    {
        pairing = Pairing.Load(testDir);
        cert = pairing.Open();
        Hash = cert.GetCertHashString(HashAlgorithmName.SHA256);
        var builder = WebApplication.CreateSlimBuilder(new WebApplicationOptions { ContentRootPath = AppContext.BaseDirectory, Args = [] });
        builder.Logging.ClearProviders();
        builder.WebHost.ConfigureKestrel(k => { k.Limits.MaxRequestBodySize = 16 * 1024 * 1024; k.Limits.MaxConcurrentConnections = 12; k.Listen(IPAddress.Parse(ip), 8765, l => l.UseHttps(cert)); });
        host = builder.Build();
        host.Run(async ctx =>
        {
            var req = ctx.Request; var res = ctx.Response; res.ContentType = "text/plain; charset=utf-8"; res.Headers.CacheControl = "no-store";
            if (req.Path == "/verify") { await res.WriteAsync("Lens"); return; }
            if (!Allowed(req.Headers["X-Code"].ToString())) { res.StatusCode = 403; return; }
            if (req.Path == "/remember" && req.Method == "POST") { await res.WriteAsync(pairing.Token); return; }
            if (req.Path == "/ready")
            {
                await res.WriteAsync((options.Cloud ? "Облако OpenAI. Распознанный текст и найденные фрагменты будут отправлены в OpenAI." : "Локальная обработка на ноутбуке.") + "\n" + options.Model + (options.Strict ? "\nТолько по материалам" : "")); return;
            }
            if (req.Method != "POST" || req.Path != "/ask" || req.ContentType != "image/png" || !(req.ContentLength is > 0 and <= 16777216)) { res.StatusCode = 400; return; }
            if (!await gate.WaitAsync(0)) { await res.WriteAsync("Предыдущий вопрос ещё обрабатывается."); return; }
            try
            {
                var sw = System.Diagnostics.Stopwatch.StartNew(); using var buf = new MemoryStream();
                using var ct = CancellationTokenSource.CreateLinkedTokenSource(ctx.RequestAborted, stop.Token); ct.CancelAfter(TimeSpan.FromSeconds(135));
                await req.Body.CopyToAsync(buf, ct.Token);
                status("Распознаю текст…");
                var question = await Engine.Read(buf.ToArray()); status("Ищу ответ…");
                bool multiple = req.Headers["X-Lens-Multi"] == "1";
                bool auto = req.Headers["X-Lens-Auto"] == "1";
                if (auto && !Engine.IsQuestion(question)) { status("Жду новый вопрос"); await res.WriteAsync("SKIP"); return; }
                bool progressive = !multiple && !options.Cloud && req.Headers["X-Lens-Stream"] == "1";
                long readMs = sw.ElapsedMilliseconds, briefMs = 0;
                async Task SendLine(string value, string? explanation = null, string? sources = null)
                {
                    if (!res.HasStarted) res.ContentType = "application/x-ndjson; charset=utf-8";
                    await res.WriteAsync(System.Text.Json.JsonSerializer.Serialize(new { brief = value, question, mini = Engine.Mini(question, value), explanation = explanation ?? "", sources = sources ?? "", pending = explanation == null }) + "\n", ct.Token);
                    await res.Body.FlushAsync(ct.Token);
                }
                string? first = null;
                async Task Publish(string value)
                {
                    first = value; briefMs = sw.ElapsedMilliseconds;
                    await SendLine(value);
                    status($"Ответ за {briefMs / 1000.0:F1} с   •   Готовлю пояснение…");
                }
                while (recent.Count > 0 && DateTime.UtcNow - recent.Peek().created > TimeSpan.FromMinutes(5)) recent.Dequeue();
                string keyId = Convert.ToHexString(SHA256.HashData(System.Text.Encoding.UTF8.GetBytes((multiple ? "multi" : "one") + question)));
                Reply? cached = recent.FirstOrDefault(item => item.key == keyId).reply;
                Reply answer;
                try
                {
                    answer = cached ?? await Engine.Answer(options, question, ct.Token, progressive ? Publish : null, multiple);
                }
                catch (Exception) when (first != null && !ct.IsCancellationRequested)
                {
                    answer = new Reply(first, "Не удалось получить пояснение.");
                }
                if (first != null && answer.brief != first) answer = new Reply(first, "Не удалось получить пояснение.");
                if (cached == null && answer.explanation.Length > 0 && answer.explanation != "Не удалось получить пояснение.")
                {
                    if (recent.Count >= 8) recent.Dequeue();
                    recent.Enqueue((keyId, answer, DateTime.UtcNow));
                }
                if (progressive)
                {
                    await SendLine(answer.brief, answer.explanation, answer.sources);
                }
                else
                if (req.Headers["X-Lens-Format"] == "parts")
                {
                    res.ContentType = "application/json; charset=utf-8";
                    await res.WriteAsync(System.Text.Json.JsonSerializer.Serialize(new { answer.brief, answer.explanation, answer.sources, question, mini = multiple ? answer.mini : Engine.Mini(question, answer.brief) }), ct.Token);
                }
                else await res.WriteAsync(answer.Text(true), ct.Token); status(cached != null ? $"Повторный вопрос   •   {sw.Elapsed.TotalSeconds:F2} с" : briefMs > 0 ? $"Кадр и текст {readMs / 1000.0:F2} с   •   Ответ {briefMs / 1000.0:F2} с   •   С пояснением {sw.Elapsed.TotalSeconds:F2} с" : $"Готово за {sw.Elapsed.TotalSeconds:F1} с");
            }
            catch (Exception e) { status("Ошибка запроса"); if (!res.HasStarted && !ctx.RequestAborted.IsCancellationRequested) await res.WriteAsync(Engine.Error(e)); }
            finally { gate.Release(); }
        });
        await host.StartAsync();
    }
    public async Task Close()
    {
        stop.Cancel();
        if (host != null) { await host.StopAsync(TimeSpan.FromSeconds(2)); await host.DisposeAsync(); }
        cert?.Dispose();
    }
}

