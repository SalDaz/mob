using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text.Json;
using QRCoder;
using System.Diagnostics;
static class Program
{
    [STAThread]
    static void Main(string[] args)
    {
        ApplicationConfiguration.Initialize(); if (args.Length == 1 && args[0] == "--self-test") { Environment.ExitCode = Test.Verify().GetAwaiter().GetResult(); return; }
        if (args.Length == 2 && args[0] == "--test") { Test.Run(args[1]).GetAwaiter().GetResult(); return; }
        Application.Run(new Desk(args.Length == 2 && args[0] == "--loopback" ? args[1] : null));
    }
}
sealed class Desk : Form
{
    static readonly Color Green = Color.FromArgb(18, 77, 72), Ink = Color.FromArgb(24, 47, 45), Paper = Color.FromArgb(244, 248, 245);
    readonly ComboBox mode = new(), model = new(), address = new();
    Reply? last;
    readonly CheckBox shortMode = new() { Text = "Кратко", Checked = true };
    readonly Button copy = new() { Enabled = false };
    readonly TextBox key = new(), question = new(), answer = new();
    readonly CheckBox strict = new() { Text = "Только по материалам" };
    readonly Label info = new(), files = new(), code = new(), fp = new(), status = new();
    readonly PictureBox picture = new() { SizeMode = PictureBoxSizeMode.Zoom };
    readonly Panel settings = new(), right = new();
    readonly Button toggle = new(), ask = new(), download = new(), reload = new();
    readonly Dictionary<string, Part[]> notes = new();
    readonly List<string> installed = new();
    readonly string? testDir;
    Server? server;
    T Put<T>(Control parent, T c, int x, int y, int w, int h) where T : Control
    {
        c.SetBounds(x, y, w, h); parent.Controls.Add(c); return c;
    }
    Label TextAt(Control p, string s, int x, int y, int w, int h, int size = 10, bool bold = false, Label? label = null)
    {
        Label l = label ?? new Label(); l.Text = s; l.Font = new Font("Segoe UI", size, bold ? FontStyle.Bold : FontStyle.Regular); l.ForeColor = Ink; l.AutoEllipsis = true; return Put(p, l, x, y, w, h);
    }
    Button Btn(Control p, string s, int x, int y, int w, Button? b = null, bool main = false)
    {
        b ??= new Button(); b.Text = s; b.FlatStyle = FlatStyle.Flat; b.FlatAppearance.BorderSize = 0; b.BackColor = main ? Green : Color.FromArgb(222, 237, 230); b.ForeColor = main ? Color.White : Green; b.Cursor = Cursors.Hand; return Put(p, b, x, y, w, 36);
    }
    public Desk(string? test)
    {
        testDir = test; Text = "Линза 1.3   /   Помощник по материалам"; Font = new Font("Segoe UI", 10); ForeColor = Ink; BackColor = Paper;
        AutoScaleDimensions = new SizeF(96, 96); AutoScaleMode = AutoScaleMode.Dpi; ClientSize = new Size(868, 672); FormBorderStyle = FormBorderStyle.FixedSingle; MaximizeBox = false; StartPosition = FormStartPosition.CenterScreen;
        TextAt(this, "Линза", 24, 15, 175, 46, 23, true);
        TextAt(this, "ANDROID    /    ВОПРОСЫ С ЭКРАНА", 555, 30, 282, 26, 10, true).TextAlign = ContentAlignment.TopRight;
        Put(this, settings, 22, 74, 492, 355); settings.BackColor = Color.White;
        Put(this, right, 530, 74, 316, 535); right.BackColor = Color.White;
        TextAt(settings, "01    Обработка", 18, 12, 330, 32, 14, true);
        mode.DropDownStyle = ComboBoxStyle.DropDownList; mode.Items.AddRange(["На ноутбуке", "OpenAI API"]); Put(settings, mode, 20, 52, 154, 30);
        Put(settings, model, 184, 52, 285, 30);
        TextAt(settings, "", 18, 88, 455, 47, 10, false, info);
        Btn(settings, "Список моделей", 20, 140, 162, reload); Btn(settings, "Скачать выбранную", 193, 140, 201, download);
        key.UseSystemPasswordChar = true; key.PlaceholderText = "Ключ OpenAI API • только в памяти сеанса"; Put(settings, key, 20, 142, 449, 32);
        TextAt(settings, "02    Материалы", 18, 190, 440, 32, 14, true);
        Btn(settings, "Добавить файлы", 20, 230, 168).Click += async (_, _) => await Add();
        Btn(settings, "Очистить", 198, 230, 106).Click += (_, _) => { notes.Clear(); strict.Checked = false; UpdateNotes(); };
        Put(settings, strict, 20, 273, 447, 28); TextAt(settings, "", 18, 308, 451, 42, 9, false, files); UpdateNotes();
        TextAt(this, "Без телефона", 23, 443, 184, 30, 13, true);
        Put(this, shortMode, 238, 439, 115, 34); shortMode.CheckedChanged += (_, _) => RenderAnswer();
        Btn(this, "Копировать", 380, 435, 134, copy).Click += (_, _) =>
        {
            if (last == null) return;
            try { Clipboard.SetText(last.Text(!shortMode.Checked, false)); status.Text = "Ответ скопирован"; } catch { status.Text = "Буфер обмена занят. Повторите попытку."; }
        };
        question.KeyDown += async (_, e) => { if (e.KeyCode == Keys.Enter && ask.Enabled) { e.SuppressKeyPress = true; await Ask(); } };
        question.PlaceholderText = "Введите вопрос"; Put(this, question, 23, 483, 347, 30);
        Btn(this, "Спросить", 380, 477, 134, ask, true).Click += async (_, _) => await Ask();
        answer.Multiline = true; answer.ReadOnly = true; answer.ScrollBars = ScrollBars.Vertical; answer.BackColor = Color.White; answer.BorderStyle = BorderStyle.FixedSingle; Put(this, answer, 23, 523, 491, 86);
        TextAt(right, "03    Телефон", 19, 12, 280, 35, 14, true);
        address.DropDownStyle = ComboBoxStyle.DropDownList; Put(right, address, 20, 52, 276, 30);
        var ips = NetworkInterface.GetAllNetworkInterfaces().Where(n => n.OperationalStatus == OperationalStatus.Up).SelectMany(n => n.GetIPProperties().UnicastAddresses).Where(a => a.Address.AddressFamily == AddressFamily.InterNetwork).Select(a => a.Address.ToString()).Distinct().OrderBy(x => x.StartsWith("192.168.") ? 0 : x.StartsWith("10.") ? 1 : 2).ToList();
        if (test != null) ips = ["127.0.0.1"];
        foreach (var a in ips) address.Items.Add(a); if (ips.Count > 0) address.SelectedIndex = 0;
        Btn(right, "Запустить подключение", 20, 96, 276, toggle, true).Click += async (_, _) => await Switch();
        TextAt(right, "", 18, 148, 285, 48, 18, true, code).TextAlign = ContentAlignment.MiddleCenter;
        TextAt(right, "", 8, 196, 300, 33, 10, true, fp).TextAlign = ContentAlignment.MiddleCenter;
        Put(right, picture, 52, 230, 212, 212);
        TextAt(right, "Сверьте отпечаток при первом входе. QR содержит код подключения.", 19, 445, 278, 45, 9);
        Btn(right, "Отозвать доступ телефонов", 20, 490, 276).Click += async (_, _) =>
        {
            if (!toggle.Enabled) return;
            if (MessageBox.Show("Остановить подключение и забыть все телефоны? Потребуется новый код.", "Линза", MessageBoxButtons.YesNo) != DialogResult.Yes) return;
            try { if (server != null) await Switch(); Pairing.Reset(testDir); status.Text = "Доступ отозван. Запустите подключение заново."; } catch (Exception ex) { status.Text = ex.Message; }
        };
        TextAt(this, "", 23, 627, 820, 36, 10, true, status);
        mode.SelectedIndexChanged += (_, _) => ChangeMode();
        model.TextChanged += (_, _) => Describe();
        reload.Click += async (_, _) => await RefreshModels(); download.Click += async (_, _) => await Pull();
        mode.SelectedIndex = 0;
        Shown += async (_, _) => { await RefreshModels(); if (testDir != null) { notes["notes"] = Engine.Index(Path.Combine(testDir, "notes.txt")); strict.Checked = true; UpdateNotes(); await Switch(); using (var preview = new Bitmap(Width, Height)) { DrawToBitmap(preview, new Rectangle(0, 0, Width, Height)); preview.Save(Path.Combine(testDir, "desk.png")); } if (server != null) File.WriteAllLines(Path.Combine(testDir, "pair.txt"), [server.Pin, server.Hash]); } };
        FormClosed += (_, _) => { if (server != null) _ = server.Close(); };
    }
    void UpdateNotes() { files.Text = notes.Count == 0 ? "Поддерживаются PDF с текстом, DOCX, TXT и MD." : $"Файлов: {notes.Count}   •   Фрагментов: {notes.Values.Sum(n => n.Length)}\n" + string.Join(", ", notes.Keys.Select(Path.GetFileName)); }
    async Task Add()
    {
        using var dlg = new OpenFileDialog { Multiselect = true, Filter = "Материалы|*.pdf;*.txt;*.md;*.docx" };
        if (dlg.ShowDialog() != DialogResult.OK) return;
        Lock(true); status.Text = "Чтение файлов…";
        foreach (string f in dlg.FileNames) { try { notes[f] = await Task.Run(() => Engine.Index(f)); } catch (Exception e) { MessageBox.Show(Path.GetFileName(f) + "\n" + e.Message); } }
        UpdateNotes(); Lock(false); status.Text = "Материалы обновлены.";
    }
    void ChangeMode()
    {
        bool cloud = mode.SelectedIndex == 1; key.Visible = cloud; reload.Visible = download.Visible = !cloud;
        model.Items.Clear(); model.DropDownStyle = cloud ? ComboBoxStyle.DropDown : ComboBoxStyle.DropDownList;
        if (cloud) model.Items.Add("gpt-6.1-terra"); else foreach (var name in new[] { "qwen3:4b-instruct", "qwen3:1.7b", "qwen3:8b" }.Concat(installed).Distinct()) model.Items.Add(name);
        model.SelectedIndex = 0; Describe();
    }
    void Describe()
    {
        info.Text = mode.SelectedIndex == 1 ? "В OpenAI уйдут текст экрана и найденные фрагменты. API оплачивается отдельно. Имя модели можно изменить." : model.Text switch
        {
            "qwen3:4b-instruct" => "2,5 ГБ  •  Рекомендуется для RTX 3050 Ti (4 ГБ).\nЧасть вычислений может выполняться на процессоре.",
            "qwen3:1.7b" => "1,4 ГБ  •  Для простых вопросов и поиска фактов.\nМеньше нагрузка, выше риск ошибок.",
            "qwen3:8b" => "5,2 ГБ  •  В 4 ГБ видеопамяти не помещается.\nПотребует ОЗУ и процессор. Возможны задержки.",
            _ => "Модель из Ollama. Нужна поддержка чата."
        };
        download.Enabled = !installed.Contains(model.Text); download.Text = download.Enabled ? "Скачать выбранную" : "Установлена";
    }
    async Task RefreshModels()
    {
        try
        {
            using var ct = new CancellationTokenSource(4500);
            using var json = JsonDocument.Parse(await Engine.Http.GetStringAsync(Engine.Api + "tags", ct.Token)); installed.Clear();
            foreach (var m in json.RootElement.GetProperty("models").EnumerateArray())
            {
                var n = m.GetProperty("name").GetString()!;
                if (!m.TryGetProperty("remote_model", out _) && !n.Contains("cloud", StringComparison.OrdinalIgnoreCase)) installed.Add(n);
            }
            if (mode.SelectedIndex == 0) { string sel = model.Text; ChangeMode(); if (model.Items.Contains(sel)) model.SelectedItem = sel; }
            status.Text = "Ollama подключена    •    Локальных моделей: " + installed.Count;
        }
        catch { status.Text = "Откройте Ollama и обновите список моделей."; }
    }
    async Task Pull()
    {
        string name = model.Text; if (!new[] { "qwen3:4b-instruct", "qwen3:1.7b", "qwen3:8b" }.Contains(name)) return;
        Lock(true);
        try
        {
            using var client = new HttpClient { Timeout = Timeout.InfiniteTimeSpan };
            using var req = new HttpRequestMessage(HttpMethod.Post, Engine.Api + "pull") { Content = System.Net.Http.Json.JsonContent.Create(new { model = name, stream = true }) };
            using var r = await client.SendAsync(req, HttpCompletionOption.ResponseHeadersRead); r.EnsureSuccessStatusCode();
            using var sr = new StreamReader(await r.Content.ReadAsStreamAsync());
            while (await sr.ReadLineAsync() is string line) { using var doc = JsonDocument.Parse(line); var z = doc.RootElement; if (z.TryGetProperty("error", out var err)) throw new Exception(err.GetString()); status.Text = "Загрузка " + name + "  " + (z.TryGetProperty("completed", out var done) ? $"{done.GetDouble() / 1e9:F2} ГБ" : z.GetProperty("status").GetString()); }
            await RefreshModels();
        }
        catch (Exception e) { status.Text = Engine.Error(e); }
        finally { Lock(false); }
    }
    Options Config()
    {
        bool cloud = mode.SelectedIndex == 1;
        if (cloud && (key.Text.Trim() == "" || model.Text.Trim() == "")) throw new Exception("Введите ключ API и имя модели.");
        if (!cloud && !installed.Contains(model.Text)) throw new Exception("Обновите список моделей или скачайте модель.");
        if (strict.Checked && notes.Count == 0) throw new Exception("Добавьте хотя бы один файл.");
        return new(model.Text.Trim(), key.Text.Trim(), cloud, strict.Checked, notes.Values.SelectMany(x => x).ToArray());
    }
    void Lock(bool locked) { settings.Enabled = !locked && server == null; address.Enabled = settings.Enabled; toggle.Enabled = ask.Enabled = !locked; }
    void RenderAnswer() { if (last != null) answer.Text = last.Text(!shortMode.Checked).ReplaceLineEndings(); }
    async Task Ask()
    {
        if (string.IsNullOrWhiteSpace(question.Text)) { question.Focus(); return; }
        Lock(true); copy.Enabled = false; last = null; answer.Text = "Ищу ответ…"; try
        {
            var t = Stopwatch.StartNew();
            last = await Engine.Answer(Config(), question.Text, CancellationToken.None, brief =>
            {
                last = new Reply(brief); RenderAnswer(); copy.Enabled = true;
                status.Text = $"Ответ за {t.Elapsed.TotalSeconds:F1} с   •   Готовлю пояснение…"; return Task.CompletedTask;
            }); RenderAnswer(); status.Text = $"Готово за {t.Elapsed.TotalSeconds:F1} с"; copy.Enabled = true;
        }
        catch (Exception e) { answer.Text = Engine.Error(e); }
        finally { Lock(false); }
    }
    void Report(string s) { if (!IsDisposed && IsHandleCreated) BeginInvoke(() => { status.Text = s; if (testDir != null) File.AppendAllText(Path.Combine(testDir, "events.txt"), s + "\n"); }); }
    async Task Switch()
    {
        Lock(true);
        try
        {
            if (server != null) { await server.Close(); server = null; code.Text = fp.Text = ""; picture.Image?.Dispose(); picture.Image = null; toggle.Text = "Запустить подключение"; status.Text = "Подключение закрыто."; return; }
            if (address.Text == "") throw new Exception("Выберите адрес сетевого адаптера.");
            var cfg = Config(); server = new Server(cfg, address.Text, Report, testDir); await server.Start();
            code.Text = "Код   " + server.Pin; fp.Text = "Отпечаток   " + server.Hash[..12];
            using var qr = QRCoder.QRCodeGenerator.GenerateQrCode($"lensqr://pair?ip={address.Text}&code={server.Pin}&hash={server.Hash}", QRCodeGenerator.ECCLevel.M);
            using var image = new QRCode(qr); picture.Image = image.GetGraphic(5);
            toggle.Text = "Остановить подключение"; status.Text = "Ожидаю вопрос   •   HTTPS   •   " + address.Text + "   •   " + cfg.Model;
        }
        catch (Exception e) { if (server != null) { try { await server.Close(); } catch { } server = null; } status.Text = Engine.Error(e); }
        finally { Lock(false); }
    }
}


