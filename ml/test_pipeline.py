import json
from ml.app import AnalyzeRequest, Detector, analyze, models

human = """Geçen hafta sonu nihayet memlekete gittim. Annem bütün gün mutfakta döndü, ben de bahçede babama yardım ettim. Akşamüstü çayı demledik, komşular geldi. Çocukken bu bahçede oynadığımız aklıma geldi; salıncak hâlâ orada, biraz paslanmış. Babam "artık kimse binmiyor" dedi, güldük. Pazartesi dönerken otobüste uyuyakalmışım, ineceğim durağı kaçırdım. Neyse, iyi geldi yine de."""

ai = """Yapay zekâ, günümüzde eğitimden sağlığa kadar birçok alanda köklü dönüşümlere yol açmaktadır. Özellikle son yıllarda gelişen büyük dil modelleri, bilgiye erişim biçimimizi önemli ölçüde değiştirmiştir. Bu teknolojilerin sunduğu olanaklar, verimliliği artırma ve karar süreçlerini iyileştirme potansiyeli taşımaktadır. Ancak bu dönüşümün beraberinde getirdiği etik sorumluluklar da göz ardı edilmemelidir. Sonuç olarak, yapay zekânın insan odaklı bir yaklaşımla ele alınması, sürdürülebilir bir gelecek açısından büyük önem taşımaktadır."""

mixed = """Geçen hafta sınav haftasıydı ve gerçekten kafam çok karışıktı. Kütüphanede sabaha kadar oturup not çıkardım, sonra bir arkadaşım yapay zekâya özet çıkarttırmayı önerdi. Önce saçma buldum ama denedim; üç sayfalık konuyu iki dakikada toparladı. Yine de kendi cümlelerimle yazdım, çünkü hocanın üslubu hemen anladığını biliyorum.

Yapay zekâ, günümüzde eğitimden sağlığa kadar birçok alanda köklü dönüşümlere yol açmaktadır. Özellikle son yıllarda gelişen büyük dil modelleri, bilgiye erişim biçimimizi önemli ölçüde değiştirmiştir. Bu teknolojilerin sunduğu olanaklar, verimliliği artırma ve karar süreçlerini iyileştirme potansiyeli taşımaktadır. Ancak bu dönüşümün beraberinde getirdiği etik sorumluluklar da göz ardı edilmemelidir. Sonuç olarak, yapay zekânın insan odaklı bir yaklaşımla ele alınması, sürdürülebilir bir gelecek açısından büyük önem taşımaktadır."""

models.tr = Detector("ads2009/turkish-ai-text-detector-berturk-v11-gemini", 1, "BERTurk v11")
models.tr.warmup()
try:
    models.en = Detector("fakespot-ai/roberta-base-ai-text-detection-v1", 1, "RoBERTa · EN")
    models.en.warmup()
except Exception as exc:
    print("EN model failed:", exc)
    models.en = None

for name, text in [("human", human), ("ai", ai), ("mixed", mixed)]:
    out = analyze(AnalyzeRequest(text=text))
    print("\n===", name, "===")
    print(json.dumps(out.model_dump(), ensure_ascii=False, indent=2))
