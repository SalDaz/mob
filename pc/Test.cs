static class Test
{
    public static async Task<int> Verify()
    {
        try
        {
            void Check(bool ok, string name) { if (!ok) throw new InvalidDataException(name); }
            const string quiz = "Какая столица у Австралии?\nА. Сидней\nБ. Канберра";
            Check(Engine.IsQuestion(quiz), "Question");
            Check(!Engine.IsQuestion("Добро пожаловать"), "Ignore title");
            Check(Engine.Mini(quiz, "Б. Канберра") == "Б", "Cyrillic letter");
            Check(Engine.Mini("Выберите\n1. Да\n2. Нет", "1. Да") == "1", "Number");
            Check(Engine.Mini("Назовите число", "37. Ответ") == "37. Ответ", "Open ended");
            Check(Engine.Mini(quiz, "В. Отсутствует") == "В. Отсутствует", "Missing option");
            var options = new Options("unused", "", false, true, []);
            var answer = await Engine.Answer(options, quiz, CancellationToken.None);
            Check(answer.brief.StartsWith("В материалах нет"), "No context");
            var folder = Path.Combine(Path.GetTempPath(), Guid.NewGuid().ToString("N"));
            try
            {
                var first = Pairing.Load(folder);
                Check(Pairing.Load(folder).Token == first.Token, "Persistence");
                Pairing.Reset(folder);
                Check(first.Token != Pairing.Load(folder).Token, "Revocation");
            }
            finally { if (Directory.Exists(folder)) { Pairing.Reset(folder); Directory.Delete(folder); } }
            return 0;
        }
        catch { return 1; }
    }


    public static async Task Run(string folder)
    {
        try
        {
            string q = await Engine.Read(File.ReadAllBytes(Path.Combine(folder, "question.png")));
            File.WriteAllText(Path.Combine(folder, "log.txt"), q + "\n");
            var notes = Directory.GetFiles(folder, "notes.*").SelectMany(Engine.Index).ToArray();
            var opt = new Options("qwen3:4b-instruct", "", false, true, notes);
            var sw = System.Diagnostics.Stopwatch.StartNew();
            var result = await Engine.Answer(opt, q, CancellationToken.None);
            File.AppendAllText(Path.Combine(folder, "log.txt"), $"{notes.Length} blocks\n{result}\n{sw.Elapsed}");
        }
        catch (Exception ex) { File.AppendAllText(Path.Combine(folder, "log.txt"), ex.ToString()); }
    }
}

