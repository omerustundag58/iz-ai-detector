import os
import sys
import torch
import torch.nn.functional as F
from transformers import AutoConfig, AutoModelForSequenceClassification, AutoTokenizer

MODEL_ID = sys.argv[1]

human = """Geçen hafta sonu nihayet memlekete gittim. Annem bütün gün mutfakta döndü, ben de bahçede babama yardım ettim. Akşamüstü çayı demledik, komşular geldi. Çocukken bu bahçede oynadığımız aklıma geldi; salıncak hâlâ orada, biraz paslanmış. Babam "artık kimse binmiyor" dedi, güldük. Pazartesi dönerken otobüste uyuyakalmışım, ineceğim durağı kaçırdım. Neyse, iyi geldi yine de."""

ai = """Yapay zekâ, günümüzde eğitimden sağlığa kadar birçok alanda köklü dönüşümlere yol açmaktadır. Özellikle son yıllarda gelişen büyük dil modelleri, bilgiye erişim biçimimizi önemli ölçüde değiştirmiştir. Bu teknolojilerin sunduğu olanaklar, verimliliği artırma ve karar süreçlerini iyileştirme potansiyeli taşımaktadır. Ancak bu dönüşümün beraberinde getirdiği etik sorumluluklar da göz ardı edilmemelidir. Sonuç olarak, yapay zekânın insan odaklı bir yaklaşımla ele alınması, sürdürülebilir bir gelecek açısından büyük önem taşımaktadır."""

config = AutoConfig.from_pretrained(MODEL_ID)
print("id2label:", getattr(config, "id2label", None))
print("num_labels:", getattr(config, "num_labels", None))

tok = AutoTokenizer.from_pretrained(MODEL_ID)
model = AutoModelForSequenceClassification.from_pretrained(MODEL_ID)
model.eval()

def score(text):
    enc = tok(text, return_tensors="pt", truncation=True, max_length=512, padding=True)
    with torch.no_grad():
        logits = model(**enc).logits
    probs = F.softmax(logits, dim=-1)[0].tolist()
    return probs

for name, text in [("human", human), ("ai", ai)]:
    print(name, [round(p, 4) for p in score(text)])
