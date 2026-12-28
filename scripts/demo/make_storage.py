#!/usr/bin/env python3
"""Makes the storage of a phone, for the demo video to search.

Usage: make_storage.py OUT_DIR [--small]

OUT_DIR stands for /storage/emulated/0, and is best exactly that folder
(see README.md here for why). In it: what a phone fills up with over a
few years (photos and videos of the camera, screenshots, what a messenger
keeps, music, downloads), some thirty thousand files, and among them a few
dozen that were written for the video: the papers of a journey to Lisbon,
a receipt that was photographed, a screenshot of a chat, a letter that was
scanned, invoices and reports. `--small` leaves the many out.

The photos, the videos and the music are not pictures and sound: each is
the beginning of such a file and as long as one would be, so that the
sizes on the screen are a phone's. The engine finds them by their names,
as it would the real ones; a picture of a few dots has no text to read.

Requires python-docx, python-pptx, openpyxl, reportlab and Pillow, and, for
the OpenDocument format, LibreOffice (soffice) on PATH; where it is
missing that one file stays a Word document.
"""
import datetime
import io
import os
import random
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile

out = os.path.abspath(sys.argv[1])
small = "--small" in sys.argv[2:]
os.makedirs(out, exist_ok=True)
random.seed(2026)
NOW = time.time()
DAY = 86400
HOUR = 3600


def path(*parts):
    full = os.path.join(out, *parts)
    os.makedirs(os.path.dirname(full), exist_ok=True)
    return full


def at(file, when):
    """Sets the time a file was last changed."""
    os.utime(file, (when, when))
    return file


def aged(file, days):
    return at(file, NOW - days * DAY)


def write(parts, text, days=30.0):
    file = path(*parts)
    with open(file, "w", encoding="utf-8") as f:
        f.write(text)
    return aged(file, days)


def on(year, month, day, hour=12, minute=0, second=0):
    """A moment of the phone's own clock, as seconds since 1970."""
    return datetime.datetime(year, month, day, hour, minute, second).timestamp()


def stamp(when, form):
    return datetime.datetime.fromtimestamp(when).strftime(form)


# ------------------------------------------------------------ spreadsheets
import openpyxl
from openpyxl.styles import Font


def sheet(parts, title, rows, days, notes=()):
    wb = openpyxl.Workbook()
    ws = wb.active
    ws.title = title
    for row in rows:
        ws.append(row)
    for cell in ws[1]:
        cell.font = Font(bold=True)
    if notes:
        more = wb.create_sheet("Notes")
        for note in notes:
            more.append([note])
    file = path(*parts)
    wb.save(file)
    return aged(file, days)


sheet(("Documents", "Travel", "Trip budget.xlsx"), "May", [
    ["What", "Planned", "Spent"],
    ["Flights, two people", 310, 296.40],
    ["Flat in Lisbon, four nights", 420, 420],
    ["Lisbon card, 72 hours", 92, 92],
    ["Day trip to Sintra", 60, 48.50],
    ["Food and coffee", 320, 301.20],
    ["Fado evening", 70, 84],
    ["Souvenirs", 50, 37.90],
], 221, notes=["Keep the daily budget under 120 euros.", "Receipts are photographed, not kept."])

sheet(("Documents", "Home", "Household budget 2026.xlsx"), "2026", [
    ["Month", "Rent", "Energy", "Food", "Left"],
    ["September", 1150, 96, 412, 388],
    ["October", 1150, 118, 436, 301],
    ["November", 1150, 141, 398, 355],
    ["December", 1150, 163, 470, 212],
], 3, notes=["Open invoice: plumber, 186.00, due 12 January.",
             "The budget for the kitchen is in the quote of the joiner."])

sheet(("Download", "Meter readings.xlsx"), "Meters", [
    ["Date", "Electricity", "Gas", "Water"],
    ["2026-09-30", 48211, 9120, 1304],
    ["2026-10-31", 48530, 9288, 1311],
    ["2026-11-30", 48902, 9571, 1319],
], 27)

# ------------------------------------------------------------------- words
import docx

d = docx.Document()
d.add_heading("Lisbon, 14 to 18 May", 0)
for line in [
    "Flights: outbound Thursday 07:40, flight TP 573, gate B22, seat 17A. Return on Monday at 19:05.",
    "The flat is in Alfama, Rua dos Remédios 41, second floor. Inês leaves the keys in the box by the door.",
]:
    d.add_paragraph(line)
d.add_heading("Thursday", 1)
for line in [
    "We arrive in Lisbon at 11:20. Metro to Santa Apolónia, then ten minutes uphill with the bags.",
    "Lunch at the harbour, a first walk through the old town, the cathedral if it is open.",
    "Dinner near the flat. An early night: the alarm was set for four.",
]:
    d.add_paragraph(line)
d.add_heading("Friday", 1)
for line in [
    "Belém in the morning: the tower, the monastery, and the pastry shop before the queue gets long.",
    "Back along the river by tram 15. The afternoon is free; the viewpoint at Graça for the sunset.",
]:
    d.add_paragraph(line)
d.add_heading("Saturday", 1)
for line in [
    "Day trip to Sintra, by train from Rossio station at 09:11. Take water and something warm.",
    "The palace on the hill first, the gardens after lunch. The last train back to Lisbon leaves at 20:40.",
    "Keep the daily budget under 120 euros; the tickets for the palace are the largest part of it.",
]:
    d.add_paragraph(line)
d.add_heading("Sunday", 1)
for line in [
    "The flea market in the morning, the tile museum after it, coffee wherever there is shade.",
    "Fado in the evening. Book a table two days ahead, and bring cash.",
]:
    d.add_paragraph(line)
d.add_heading("Monday", 1)
for line in [
    "A last walk: the bookshop, the lift, a present for the neighbours who water the plants.",
    "Leave for the airport at 16:30. The metro takes forty minutes from the flat.",
]:
    d.add_paragraph(line)
d.add_heading("To remember", 1)
for line in [
    "Lisbon is built on hills: walking shoes, and no suitcase with small wheels.",
    "The Lisbon card pays off from three museums on, and includes the trains to Sintra.",
    "Most kitchens close between three and seven.",
]:
    d.add_paragraph(line, style="List Bullet")
itinerary = path("Documents", "Travel", "Lisbon itinerary.docx")
d.save(itinerary)
aged(itinerary, 232)

d = docx.Document()
d.add_heading("Invoice", 0)
d.add_paragraph("Invoice number:          Date:")
d.add_paragraph("For: ")
d.add_paragraph("Payment is due within 14 days of the date of this invoice.")
template = path("Documents", "Work", "Invoice template.docx")
d.save(template)
aged(template, 310)

d = docx.Document()
d.add_heading("Quarterly report, third quarter", 0)
d.add_paragraph(
    "Orders grew by nine percent. Two new customers signed in August; the workshop in "
    "September was fully booked. Costs stayed within what was planned."
)
d.add_paragraph("The forecast for the fourth quarter is unchanged.")
quarterly = path("Documents", "Work", "Quarterly report Q3.docx")
d.save(quarterly)
aged(quarterly, 74)

d = docx.Document()
d.add_heading("Home contents insurance", 0)
d.add_paragraph(
    "Harbour Insurance, policy 71-3310. Furniture, clothes, bicycles and electronics in the "
    "flat are covered against fire, water and theft up to 45,000."
)
d.add_paragraph("A claim is made by telephone or by letter within fourteen days.")
contents = path("Documents", "Home", "Contents insurance.docx")
d.save(contents)
aged(contents, 420)

d = docx.Document()
d.add_heading("Letter to the landlord", 0)
d.add_paragraph("Dear Mr Haldane,")
d.add_paragraph(
    "as agreed on the telephone, I had the valve under the kitchen sink replaced on 21 October. "
    "The invoice of the plumber is attached; please let me know whether you would like to "
    "settle it with him directly."
)
d.add_paragraph("With kind regards, Astrid Lindqvist")
landlord = path("Documents", "Home", "Letter to landlord.docx")
d.save(landlord)
aged(landlord, 66)

# ------------------------------------------------------------------ slides
from pptx import Presentation

p = Presentation()
s = p.slides.add_slide(p.slide_layouts[0])
s.shapes.title.text = "Sales forecast"
s.placeholders[1].text = "First quarter of 2027"
s = p.slides.add_slide(p.slide_layouts[1])
s.shapes.title.text = "What we expect"
s.placeholders[1].text = "Orders up by a tenth\nTwo workshops a month\nThe forecast assumes no new hires"
slides = path("Documents", "Work", "Sales forecast Q1.pptx")
p.save(slides)
aged(slides, 16)

# -------------------------------------------------------------------- PDFs
from reportlab.lib import colors
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import getSampleStyleSheet
from reportlab.lib.units import mm
from reportlab.platypus import Paragraph, SimpleDocTemplate, Spacer, Table, TableStyle

styles = getSampleStyleSheet()


def pdf(parts, title, blocks, days):
    file = path(*parts)
    doc = SimpleDocTemplate(file, pagesize=A4, leftMargin=25 * mm, rightMargin=25 * mm,
                            topMargin=25 * mm, bottomMargin=25 * mm, title=title)
    story = [Paragraph(title, styles["Title"]), Spacer(1, 6 * mm)]
    for block in blocks:
        if isinstance(block, str):
            story.append(Paragraph(block, styles["BodyText"]))
            story.append(Spacer(1, 4 * mm))
        else:
            table = Table(block, hAlign="LEFT")
            table.setStyle(TableStyle([
                ("GRID", (0, 0), (-1, -1), 0.5, colors.grey),
                ("BACKGROUND", (0, 0), (-1, 0), colors.whitesmoke),
                ("FONTNAME", (0, 0), (-1, 0), "Helvetica-Bold"),
            ]))
            story.append(table)
            story.append(Spacer(1, 6 * mm))
    doc.build(story)
    return aged(file, days)


pdf(("Download", "Boarding pass Lisbon.pdf"), "Boarding pass", [
    "Passenger: A. Lindqvist. Flight TP 573 to Lisbon, Thursday 14 May, gate B22, seat 17A.",
    "Boarding closes at 07:10. One piece of cabin baggage.",
], 229)

pdf(("Download", "Flat in Alfama - booking.pdf"), "Your booking is confirmed", [
    "Four nights in Lisbon, 14 to 18 May 2026, for two guests.",
    [["Flat", "Rua dos Remédios 41, Alfama"], ["Host", "Inês"], ["Check-in", "from 12:00"],
     ["Total", "420.00"]],
    "You receive the way to the keys from your host the evening before you arrive.",
], 262)

pdf(("Download", "Invoice 4471 Northwind.pdf"), "Invoice 4471", [
    "Northwind Traders Ltd. &nbsp;&middot;&nbsp; 12 Harbour Road &nbsp;&middot;&nbsp; Bristol",
    "Invoice date: 3 November 2026. Payment is due within 30 days.",
    [["Item", "Quantity", "Price"], ["Card reader, model C2", "2", "198.00"],
     ["Mounting kit", "2", "19.00"], ["Delivery", "1", "6.50"], ["Total due", "", "223.50"]],
    "Thank you for your order. Please quote the invoice number with your payment; you "
    "will receive a confirmation by mail.",
], 55)

pdf(("Download", "Invoice 2026-114 plumber.pdf"), "Invoice 2026-114", [
    "Tom Reyes, plumber &nbsp;&middot;&nbsp; 07700 900118",
    "For A. Lindqvist, 21 October 2026: a leak under the kitchen sink found, the valve replaced.",
    [["Work", "Hours", "Amount"], ["Call-out", "", "45.00"], ["Labour", "1.5", "96.00"],
     ["Valve and fittings", "", "45.00"], ["Total", "", "186.00"]],
    "Payment within 14 days of the date of this invoice, please.",
], 67)

pdf(("Documents", "Home", "invoices", "Electricity November.pdf"), "Electricity, November 2026", [
    "Meter reading 48,902. Consumption 372 kWh.",
    "This invoice is paid by direct debit on 14 December: 141.00.",
], 24)
pdf(("Documents", "Home", "invoices", "Broadband 2026-12.pdf"), "Broadband, December 2026", [
    "Fibre 500, one month: 39.00. Paid by direct debit; this invoice is for your records.",
], 9)

pdf(("Download", "Annual report 2025.pdf"), "Avon Rowing Club: annual report 2025", [
    "<b>The year.</b> 214 members, eleven more than the year before. Both eights were on "
    "the water three times a week from March to October.",
    "<b>The boathouse.</b> The roof was repaired in spring. The annual report of the "
    "treasurer follows on the next page.",
    [["", "2025", "2024"], ["Subscriptions", "38,400", "35,900"], ["Regattas", "6,150", "5,800"],
     ["Boathouse", "-21,300", "-9,700"]],
], 290)
pdf(("Download", "Annual report 2024.pdf"), "Avon Rowing Club: annual report 2024", [
    "<b>The year.</b> 203 members. The club won the autumn head for the first time since 2011.",
    "<b>The boats.</b> A second-hand four was bought in June; the old one went to the school.",
    [["", "2024", "2023"], ["Subscriptions", "35,900", "34,200"], ["Regattas", "5,800", "6,400"],
     ["Boats", "-12,500", "-2,100"]],
], 655)

pdf(("Download", "Car insurance 2026.pdf"), "Motor insurance", [
    "Harbour Insurance, policy 55-0193. Comprehensive cover for one estate car, two named "
    "drivers, with a courtesy car while a repair is done.",
    "The insurance renews on 1 April. The excess is 250.00 for each claim.",
], 270)
pdf(("Download", "Travel insurance certificate.pdf"), "Travel insurance", [
    "Certificate for A. Lindqvist and one fellow traveller, 14 to 18 May 2026.",
    "Medical costs abroad, cancellation, and luggage up to 2,000 are insured. You receive "
    "what you paid for a doctor within a month of sending us the bill.",
    "In an emergency call +44 117 496 0199 at any hour.",
], 263)

pdf(("Download", "Concert tickets.pdf"), "Your tickets", [
    "Marble Summit, winter tour. Saturday 9 January 2027, doors 19:00.",
    [["Seat", "Row", "Price"], ["Stalls 14", "F", "42.00"], ["Stalls 15", "F", "42.00"]],
    "Show this page at the door. The tickets cannot be returned.",
], 0.09)

pdf(("Documents", "Home", "Tenancy agreement.pdf"), "Tenancy agreement", [
    "Between Mr J. Haldane, the landlord, and Ms A. Lindqvist, the tenant, for the flat on "
    "the second floor of 7 Clifton Vale, Bristol.",
    "The rent is 1,150.00 a month, due on the first. The deposit is held by the scheme.",
    "Repairs to pipes, wiring and the boiler are the landlord's; the tenant reports them "
    "without delay.",
], 900)

pdf(("Download", "School report autumn.pdf"), "Report, autumn term", [
    "Maths: confident with fractions, should show the steps of a calculation.",
    "English: reads widely; the book review was among the best of the class.",
    "Science: the project on the water cycle is due before the holidays.",
], 12)

# --------------------------------------------------------------- plain text
write(("Documents", "Travel", "Packing list.txt"), """Passport, tickets, charger
Rain jacket (Lisbon in May: showers)
Walking shoes
Camera, spare battery
Guide book, sun cream
""", 236)

write(("Documents", "Notes", "Portuguese phrases.md"), """# A few words for Lisbon

- Bom dia: good morning
- Obrigada: thank you
- A conta, por favor: the bill, please
- Um galão: a milky coffee in a glass
- Onde fica o elétrico 28?: where does tram 28 stop?
""", 240)

write(("Documents", "Notes", "Shopping list.md"), """# Saturday

- flour, butter, six eggs
- lemons, two
- oat milk
- stamps
- a card for Jonas
""", 0.02)

write(("Documents", "Notes", "Plumber.txt"), """Tom Reyes, 07700 900118
Came on 21 October: found the leak under the sink, replaced the valve.
His invoice is in Download. The landlord pays it; send him the report of the leak as well.
""", 60)

write(("Documents", "Notes", "Parcel.md"), """# Parcel for Jonas

Ask the neighbours whether they can recieve it on Friday: nobody is at home
until six. The tracking number is in the mail of the shop.
""", 18)

write(("Documents", "Notes", "Meter.md"), """# Meters

Read the meters on the last day of the month and report the reading by the 5th.
The gas meter is in the cupboard by the door.
""", 150)

write(("Documents", "Recipes", "Lemon cake.md"), """# Lemon cake

200 g butter, 200 g sugar, 4 eggs, 200 g flour, 2 lemons.

Beat butter and sugar, add the eggs one by one, fold in the flour and the
zest. Bake 45 minutes at 175 degrees. Pour the juice over it while warm.
""", 400)

write(("Download", "contacts.vcf"), """BEGIN:VCARD
VERSION:3.0
FN:Tom Reyes
TEL;TYPE=CELL:07700 900118
NOTE:plumber
END:VCARD
""", 61)

# ------------------------------------------------------------------ a book
def epub(parts, title, author, chapters, days):
    file = path(*parts)
    with zipfile.ZipFile(file, "w") as z:
        z.writestr("mimetype", "application/epub+zip", compress_type=zipfile.ZIP_STORED)
        z.writestr("META-INF/container.xml", """<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
<rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>""")
        items = "".join(f'<item id="c{n}" href="c{n}.xhtml" media-type="application/xhtml+xml"/>'
                        for n in range(len(chapters)))
        spine = "".join(f'<itemref idref="c{n}"/>' for n in range(len(chapters)))
        z.writestr("book.opf", f"""<?xml version="1.0"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">{title}</dc:identifier>
<dc:title>{title}</dc:title><dc:creator>{author}</dc:creator><dc:language>en</dc:language></metadata>
<manifest>{items}</manifest><spine>{spine}</spine></package>""")
        for n, (heading, text) in enumerate(chapters):
            z.writestr(f"c{n}.xhtml", f"""<?xml version="1.0"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>{heading}</title></head><body>
<h1>{heading}</h1><p>{text}</p></body></html>""")
    return aged(file, days)


epub(("Books", "Lisbon city guide.epub"), "Lisbon city guide", "M. Carvalho", [
    ("Seven hills", "Lisbon looks at the river from seven hills, and every one of them has a "
     "viewpoint with a kiosk that sells coffee. Begin at the top and walk down."),
    ("Alfama", "The oldest quarter kept its lanes when the rest of the city was rebuilt. "
     "Tram 28 squeezes through; on foot is quicker."),
], 250)
epub(("Books", "The Time Machine.epub"), "The Time Machine", "H. G. Wells", [
    ("I", "The Time Traveller (for so it will be convenient to speak of him) was expounding a "
     "recondite matter to us. His grey eyes shone and twinkled, and his usually pale face was "
     "flushed and animated."),
], 700)

# ------------------------------------------- pictures of written text
from PIL import Image, ImageDraw, ImageFilter, ImageFont


def font(name, size):
    for folder in ("/usr/share/fonts/truetype/dejavu", "/Library/Fonts",
                   "/System/Library/Fonts/Supplemental", "/System/Library/Fonts"):
        file = os.path.join(folder, name)
        if os.path.exists(file):
            return ImageFont.truetype(file, size)
    for fallback in ("Times New Roman.ttf", "Arial.ttf", "Helvetica.ttc"):
        for folder in ("/System/Library/Fonts/Supplemental", "/System/Library/Fonts"):
            file = os.path.join(folder, fallback)
            if os.path.exists(file):
                return ImageFont.truetype(file, size)
    return ImageFont.load_default(size)


def speckle(picture, amount):
    """A scanner's dust: a few grey dots."""
    draw = ImageDraw.Draw(picture)
    for _ in range(amount):
        x, y = random.randrange(picture.width), random.randrange(picture.height)
        draw.point((x, y), fill=random.choice([(120, 120, 120), (170, 170, 170)]))


# A letter, as a scanning app saves it: a PDF that is one picture.
page = Image.new("RGB", (1654, 2339), (250, 249, 245))
draw = ImageDraw.Draw(page)
serif, bold = font("DejaVuSerif.ttf", 40), font("DejaVuSerif-Bold.ttf", 46)
draw.text((180, 200), "Harbour Insurance", font=bold, fill=(25, 25, 30))
draw.text((180, 270), "4 Quay Street, Bristol", font=serif, fill=(25, 25, 30))
letter = [
    "17 October 2026",
    "",
    "Dear Ms Lindqvist,",
    "",
    "we are pleased to confirm that your claim number 88-2041",
    "has been accepted. The repair of the water damage in the",
    "kitchen is covered in full by your insurance.",
    "",
    "You will receive the payment of 1,860.00 within ten",
    "working days. Please keep the invoice of the plumber",
    "with your records.",
    "",
    "Yours sincerely,",
    "",
    "R. Okafor",
    "Claims department",
]
for number, line in enumerate(letter):
    draw.text((180, 480 + number * 78), line, font=serif, fill=(30, 30, 35))
page = page.rotate(0.7, resample=Image.BICUBIC, fillcolor=(250, 249, 245))
speckle(page, 900)
page = page.filter(ImageFilter.GaussianBlur(0.6))
scan = path("Documents", "Scans", "scan_0031.pdf")
page.save(scan, "PDF", resolution=200.0)
aged(scan, 71)

# A receipt, photographed on a table of a café.
RECEIPT_AT = on(2026, 5, 15, 13, 42, 8)
table = Image.new("RGB", (1500, 2000), (96, 70, 48))
grain = ImageDraw.Draw(table)
for y in range(0, 2000, 7):
    shade = random.randrange(-10, 10)
    grain.line([(0, y), (1500, y + random.randrange(-3, 3))],
               fill=(96 + shade, 70 + shade, 48 + shade), width=3)
paper = Image.new("RGBA", (860, 1500), (247, 245, 238, 255))
draw = ImageDraw.Draw(paper)
mono, mono_bold = font("DejaVuSansMono.ttf", 40), font("DejaVuSansMono-Bold.ttf", 52)
draw.text((430, 110), "CAFE ALFAMA", font=mono_bold, fill=(30, 30, 30), anchor="mm")
draw.text((430, 180), "Rua da Madalena 8, Lisboa", font=mono, fill=(30, 30, 30), anchor="mm")
receipt = [
    ("2 Espresso", "3.00"),
    ("1 Galao", "2.20"),
    ("3 Pastel de nata", "4.50"),
    ("1 Sandwich", "6.80"),
    ("", ""),
    ("TOTAL", "16.50"),
    ("Card payment", "16.50"),
]
for number, (what, price) in enumerate(receipt):
    y = 320 + number * 86
    draw.text((70, y), what, font=mono, fill=(30, 30, 30))
    draw.text((790, y), price, font=mono, fill=(30, 30, 30), anchor="ra")
draw.text((430, 1020), "15 May 2026  13:42", font=mono, fill=(30, 30, 30), anchor="mm")
draw.text((430, 1130), "Obrigado!", font=mono_bold, fill=(30, 30, 30), anchor="mm")
paper = paper.rotate(-3, resample=Image.BICUBIC, expand=True)
shadow = Image.new("RGBA", paper.size, (0, 0, 0, 0))
shadow.paste((0, 0, 0, 110), mask=paper.split()[3])
shadow = shadow.filter(ImageFilter.GaussianBlur(14))
table.paste(shadow, (318, 268), shadow)
table.paste(paper, (300, 240), paper)
photo = path("DCIM", "Camera", stamp(RECEIPT_AT, "IMG_%Y%m%d_%H%M%S.jpg"))
table.save(photo, quality=88)
at(photo, RECEIPT_AT)

# A screenshot of a chat: the host of the flat says how to get in.
CHAT_AT = on(2026, 5, 13, 21, 22, 33)
shot = Image.new("RGB", (1080, 2340), (236, 229, 221))
draw = ImageDraw.Draw(shot)
sans, sans_bold, small_sans = font("DejaVuSans.ttf", 44), font("DejaVuSans-Bold.ttf", 50), font("DejaVuSans.ttf", 30)
draw.rectangle([0, 0, 1080, 250], fill=(18, 94, 84))
draw.text((70, 36), "21:22", font=small_sans, fill=(255, 255, 255))
draw.ellipse([60, 110, 170, 220], fill=(210, 232, 226))
draw.text((210, 118), "Inês", font=sans_bold, fill=(255, 255, 255))
draw.text((210, 180), "the flat in Alfama", font=small_sans, fill=(205, 230, 224))


def bubble(top, lines, mine=False):
    width = max(draw.textlength(line, font=sans) for line in lines) + 80
    height = len(lines) * 64 + 56
    left = 1080 - 50 - width if mine else 50
    draw.rounded_rectangle([left, top, left + width, top + height], radius=34,
                           fill=(220, 248, 198) if mine else (255, 255, 255))
    for number, line in enumerate(lines):
        draw.text((left + 40, top + 26 + number * 64), line, font=sans, fill=(28, 30, 33))
    return top + height + 34


y = 330
y = bubble(y, ["Hi Astrid! Everything is ready", "for Thursday."])
y = bubble(y, ["The wifi is CasaAlfama and the", "password is sardinha2026"])
y = bubble(y, ["The keys are in the box by the", "door, the code is 4471."])
y = bubble(y, ["Wonderful, thank you!", "We land at 11:20."], mine=True)
y = bubble(y, ["Have a good flight!"])
draw.rounded_rectangle([40, 2160, 880, 2270], radius=55, fill=(255, 255, 255))
draw.text((90, 2188), "Message", font=sans, fill=(150, 155, 160))
draw.ellipse([920, 2160, 1030, 2270], fill=(18, 94, 84))
screenshot = path("Pictures", "Screenshots", stamp(CHAT_AT, "Screenshot_%Y%m%d-%H%M%S.png"))
shot.save(screenshot)
at(screenshot, CHAT_AT)

# ------------------------------------------------- the OpenDocument format
soffice = shutil.which("soffice")
if soffice:
    with tempfile.TemporaryDirectory() as profile:
        subprocess.run(
            [soffice, f"-env:UserInstallation=file://{profile}", "--headless",
             "--convert-to", "odt", "--outdir", os.path.dirname(landlord), landlord],
            check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    os.remove(landlord)
    aged(os.path.splitext(landlord)[0] + ".odt", 66)
else:
    print("no LibreOffice: the letter to the landlord stays a Word document")

# ------------------------------------------- what a phone fills up with
# (None of the words that the video searches for is in here.)
NOUNS = """garden window engine ledger meadow copper signal lantern orchard
thread anchor compass marble canvas pepper violin saddle timber feather granite
mirror puzzle ribbon summit tunnel velvet walnut zenith basket candle dragon
ember falcon glacier hammer island jungle kettle ladder magnet needle ocean
parcel quartz rocket shadow temple umbrella valley whistle yonder""".split()
VERBS = """measure gather polish repair deliver collect arrange compare borrow carry
follow paint plant print remove settle travel wander answer divide enter finish
handle listen notice order prefer remind select""".split()
ADJECTIVES = """quiet early bright narrow gentle hollow modern patient rapid silver
steady sudden tender useful violet wooden yellow distant curious""".split()
TOPICS = """ideas reading journal garden workshop errands planning sketch draft
outline agenda dinner birthday gift weekend""".split()
ARTISTS = ["The Lanterns", "Marble Summit", "Quiet Orchard", "Velvet Tunnel", "Ember & Falcon",
           "Copper Meadow", "Walnut Street", "Glacier Signal", "Orchard Thread", "Yonder Valley",
           "Silver Kettle", "Narrow Island"]
SHOWS = ["The Long Way Round", "Kitchen Table", "Small Hours", "Field Notes"]


def sentence():
    return (f"The {random.choice(ADJECTIVES)} {random.choice(NOUNS)} will "
            f"{random.choice(VERBS)} the {random.choice(NOUNS)}.")


def picture_bytes(kind, width, height):
    """A picture of a few dots, of each kind: too small to hold anything to read."""
    made = []
    for _ in range(12):
        colour = tuple(random.randrange(40, 230) for _ in range(3))
        picture = Image.new("RGB", (width, height), colour)
        ImageDraw.Draw(picture).rectangle([0, height // 2, width, height],
                                          fill=tuple(c // 2 for c in colour))
        data = io.BytesIO()
        picture.save(data, kind, **({"quality": 70} if kind != "PNG" else {}))
        made.append(data.getvalue())
    return made


JPEG = picture_bytes("JPEG", 32, 24)
PNG = picture_bytes("PNG", 24, 32)
WEBP = picture_bytes("WEBP", 32, 32)
# How other files begin.
MP4 = b"\x00\x00\x00\x18ftypmp42\x00\x00\x00\x00mp42isom"
MP3 = b"ID3\x04\x00\x00\x00\x00\x00\x00"
OGG = b"OggS\x00\x02" + bytes(20)
M4A = b"\x00\x00\x00\x18ftypM4A \x00\x00\x00\x00M4A mp42"
MKV = b"\x1a\x45\xdf\xa3"


def stand_in(file, start, size, when):
    """A file that begins like one of its kind and is as long as one."""
    with open(file, "wb") as f:
        f.write(start)
        if size > len(start):
            f.truncate(size)
    at(file, when)


def spread(count, years, most_recent=0.0):
    """Moments of the last years, more of them lately, the newest first; by day."""
    moments = []
    for _ in range(count):
        days = most_recent + (random.random() ** 1.6) * years * 365
        day = NOW - days * DAY
        base = datetime.datetime.fromtimestamp(day).replace(hour=0, minute=0, second=0).timestamp()
        moment = base + random.randrange(8 * HOUR, 23 * HOUR)
        if moment < NOW - 600:
            moments.append(moment)
    return sorted(moments, reverse=True)


def fill():
    made = 0
    kb, mb = 1000, 1000 * 1000

    # The camera: three and a half years of photos, and some videos.
    for when in spread(7600, 3.5):
        stand_in(path("DCIM", "Camera", stamp(when, "IMG_%Y%m%d_%H%M%S.jpg")),
                 random.choice(JPEG), random.randrange(1800 * kb, 6400 * kb), when)
        made += 1
    for when in spread(310, 3.5, most_recent=0.3):
        stand_in(path("DCIM", "Camera", stamp(when, "VID_%Y%m%d_%H%M%S.mp4")),
                 MP4, random.randrange(12 * mb, 900 * mb), when)
        made += 1
    # The days in Lisbon, in an album of their own.
    for number in range(140):
        when = on(2026, 5, 14, 11, 40) + random.randrange(4 * DAY + 5 * HOUR)
        stand_in(path("Pictures", "Lisbon 2026", stamp(when, "IMG_%Y%m%d_%H%M%S.jpg")),
                 random.choice(JPEG), random.randrange(2200 * kb, 6400 * kb), when)
        made += 1
    for when in spread(1150, 3.0):
        stand_in(path("Pictures", "Screenshots", stamp(when, "Screenshot_%Y%m%d-%H%M%S.png")),
                 random.choice(PNG), random.randrange(160 * kb, 1900 * kb), when)
        made += 1

    # What a messenger keeps.
    media = ("Android", "media", "com.whatsapp", "WhatsApp", "Media")
    counter = {}

    def numbered(when, form):
        day = stamp(when, "%Y%m%d")
        counter[(form, day)] = counter.get((form, day), 0) + 1
        return form.format(day=day, n=counter[(form, day)])

    for when in spread(10400, 3.0):
        sent = ("Sent",) if random.random() < 0.12 else ()
        stand_in(path(*media, "WhatsApp Images", *sent, numbered(when, "IMG-{day}-WA{n:04}.jpg")),
                 random.choice(JPEG), random.randrange(50 * kb, 420 * kb), when)
        made += 1
    for when in spread(520, 3.0):
        stand_in(path(*media, "WhatsApp Video", numbered(when, "VID-{day}-WA{n:04}.mp4")),
                 MP4, random.randrange(900 * kb, 62 * mb), when)
        made += 1
    for when in spread(4900, 2.5):
        week = stamp(when, "%Y%W")
        stand_in(path(*media, "WhatsApp Voice Notes", week, numbered(when, "PTT-{day}-WA{n:04}.opus")),
                 OGG, random.randrange(6 * kb, 380 * kb), when)
        made += 1
    for number in range(1700):
        when = NOW - random.random() * 900 * DAY
        stand_in(path(*media, "WhatsApp Stickers", f"STK-{stamp(when, '%Y%m%d')}-WA{number:04}.webp"),
                 random.choice(WEBP), random.randrange(8 * kb, 90 * kb), when)
        made += 1
    for when in spread(180, 3.0, most_recent=2):
        pdf((*media, "WhatsApp Documents", numbered(when, "DOC-{day}-WA{n:04}.pdf")),
            f"{random.choice(TOPICS).capitalize()}: {random.choice(NOUNS)}",
            [" ".join(sentence() for _ in range(4))], (NOW - when) / DAY)
        made += 1
    for when in spread(900, 2.0):
        kind = random.choice(["Telegram Images", "Telegram Images", "Telegram Video", "Telegram Documents"])
        if kind == "Telegram Images":
            name, start, size = stamp(when, "IMG_%Y%m%d_%H%M%S_") + f"{random.randrange(100, 999)}.jpg", random.choice(JPEG), random.randrange(40 * kb, 300 * kb)
        elif kind == "Telegram Video":
            name, start, size = stamp(when, "VID_%Y%m%d_%H%M%S_") + f"{random.randrange(100, 999)}.mp4", MP4, random.randrange(2 * mb, 80 * mb)
        else:
            name, start, size = f"{random.choice(NOUNS)}-{random.choice(NOUNS)}-{random.randrange(10, 99)}.zip", None, 0
        file = path("Telegram", kind, name)
        if start is None:
            with zipfile.ZipFile(file, "w") as z:
                z.writestr("readme.txt", sentence())
            at(file, when)
        else:
            stand_in(file, start, size, when)
        made += 1

    # Music, podcasts, recordings: names only.
    for artist in ARTISTS:
        for album in range(random.randrange(3, 7)):
            title = f"{random.choice(ADJECTIVES).capitalize()} {random.choice(NOUNS).capitalize()}"
            when = NOW - (300 + album * 260 + random.randrange(200)) * DAY
            for track in range(1, random.randrange(9, 15)):
                name = f"{track:02} {random.choice(VERBS).capitalize()} the {random.choice(NOUNS)}.mp3"
                stand_in(path("Music", artist, title, name), MP3, random.randrange(3 * mb, 11 * mb), when)
                made += 1
            stand_in(path("Music", artist, title, "cover.jpg"), random.choice(JPEG), random.randrange(90 * kb, 400 * kb), when)
            made += 1
    for show in SHOWS:
        for episode in range(1, 46):
            when = NOW - episode * 7 * DAY - random.randrange(DAY)
            name = f"{show} {200 - episode}: {random.choice(ADJECTIVES)} {random.choice(NOUNS)}.mp3"
            stand_in(path("Podcasts", show, name), MP3, random.randrange(22 * mb, 78 * mb), when)
            made += 1
    for number, when in enumerate(reversed(spread(118, 2.0, most_recent=0.2)), start=1):
        stand_in(path("Recordings", f"Voice {number:03}.m4a"), M4A, random.randrange(120 * kb, 9 * mb), when)
        made += 1
    for folder, names in (("Ringtones", ["Marimba", "Harp", "Old telephone"]),
                          ("Notifications", ["Drop", "Pebble", "Chime"]), ("Alarms", ["Morning", "Kettle"])):
        for name in names:
            stand_in(path(folder, f"{name}.ogg"), OGG, random.randrange(20 * kb, 400 * kb), NOW - 1200 * DAY)
            made += 1
    for number in range(28):
        title = f"{random.choice(ADJECTIVES).capitalize()} {random.choice(NOUNS).capitalize()}"
        year = random.randrange(1994, 2026)
        kind, start = random.choice([("mkv", MKV), ("mp4", MP4)])
        stand_in(path("Movies", f"{title} ({year}).{kind}"), start, random.randrange(700 * mb, 2400 * mb),
                 NOW - random.randrange(30, 900) * DAY)
        made += 1

    # Downloads: tickets, statements, manuals, archives, apps.
    for month in range(1, 37):
        when = NOW - month * 30.4 * DAY
        pdf(("Download", f"Statement {stamp(when, '%Y-%m')}.pdf"), f"Statement, {stamp(when, '%B %Y')}",
            [[["Date", "What", "Amount"]] + [[stamp(when + n * DAY, "%d %b"), f"{random.choice(NOUNS)} {random.choice(NOUNS)}",
                                              f"{random.randrange(4, 190)}.{random.randrange(10, 99)}"] for n in range(8)],
             "You receive this statement once a month. Tell us within six weeks if something in it is not right."],
            month * 30.4)
        made += 1
    for number in range(150):
        when = NOW - random.random() * 1100 * DAY
        pdf(("Download", f"{random.choice(NOUNS)}-{random.choice(NOUNS)}-{random.randrange(100, 999)}.pdf"),
            f"{random.choice(ADJECTIVES).capitalize()} {random.choice(NOUNS)}: instructions",
            [" ".join(sentence() for _ in range(5)), " ".join(sentence() for _ in range(5))], (NOW - when) / DAY)
        made += 1
    for number in range(70):
        when = NOW - random.random() * 1100 * DAY
        file = path("Download", f"{random.choice(NOUNS)}_{random.choice(NOUNS)}_{random.randrange(10, 99)}.zip")
        with zipfile.ZipFile(file, "w") as z:
            z.writestr("readme.txt", sentence())
        at(file, when)
        made += 1
    for number in range(40):
        when = NOW - random.random() * 900 * DAY
        stand_in(path("Download", f"{random.choice(NOUNS)}-{random.randrange(1, 9)}.{random.randrange(0, 20)}.apk"),
                 b"PK\x03\x04", random.randrange(4 * mb, 140 * mb), when)
        made += 1
    for number in range(160):
        when = NOW - random.random() * 1100 * DAY
        stand_in(path("Download", f"{random.choice(ADJECTIVES)}-{random.choice(NOUNS)}-{random.randrange(1000, 9999)}.jpg"),
                 random.choice(JPEG), random.randrange(60 * kb, 2400 * kb), when)
        made += 1

    # Notes: six years of them.
    for year in range(2021, 2027):
        for number in range(260):
            month, day = random.randrange(1, 13), random.randrange(1, 29)
            topic = random.choice(TOPICS)
            file = path("Documents", "Notes", str(year), f"{year}-{month:02}-{day:02} {topic} {number:03}.md")
            with open(file, "w") as f:
                f.write(f"# {topic.capitalize()}\n\n" + " ".join(sentence() for _ in range(6)) + "\n")
            aged(file, 20 + (2026 - year) * 365 + random.randrange(300))
            made += 1
    for number in range(44):
        title = f"The {random.choice(ADJECTIVES).capitalize()} {random.choice(NOUNS).capitalize()}"
        epub(("Books", f"{title}.epub"), title, "A. N. Author",
             [("One", " ".join(sentence() for _ in range(12)))], random.randrange(40, 1200))
        made += 1

    # What other apps keep for themselves: Android lets nobody read it.
    for app in ("com.whatsapp", "org.telegram.messenger", "com.spotify.music", "com.android.chrome"):
        for number in range(6):
            stand_in(path("Android", "data", app, "cache", f"{number:08x}.tmp"), b"\x00", 4 * kb, NOW - number * DAY)
        stand_in(path("Android", "obb", app, f"main.{random.randrange(100, 900)}.{app}.obb"), b"PK\x03\x04", 30 * mb, NOW - 200 * DAY)
    return made


# What came in today: the newest files, which an empty search box lists.
kb, mb = 1000, 1000 * 1000
for minutes, parts, start, size in [
    (7, ("Pictures", "Screenshots", "Screenshot_{d}-{t}.png"), None, 640 * kb),
    (34, ("DCIM", "Camera", "IMG_{d}_{t}.jpg"), None, 3900 * kb),
    (35, ("DCIM", "Camera", "IMG_{d}_{t}.jpg"), None, 4200 * kb),
    (58, ("DCIM", "Camera", "VID_{d}_{t}.mp4"), b"\x00\x00\x00\x18ftypmp42\x00\x00\x00\x00mp42isom", 184 * mb),
    (95, ("Recordings", "Voice 119.m4a"), b"\x00\x00\x00\x18ftypM4A \x00\x00\x00\x00M4A mp42", 2300 * kb),
]:
    when = NOW - minutes * 60
    name = parts[-1].format(d=stamp(when, "%Y%m%d"), t=stamp(when, "%H%M%S"))
    if name.startswith("Screenshot_"):
        name = stamp(when, "Screenshot_%Y%m%d-%H%M%S.png")
    file = path(*parts[:-1], name)
    if start is None:
        picture = Image.new("RGB", (32, 24), (90, 120, 170))
        picture.save(file, "PNG" if name.endswith(".png") else "JPEG")
        start = open(file, "rb").read()
    with open(file, "wb") as f:
        f.write(start)
        f.truncate(size)
    at(file, when)

if not small:
    print(f"{fill()} more files")


def settle(top):
    """A folder was changed when the newest thing was put into it; one that
    holds only folders, when the first of those was made."""
    made = {}
    for folder, folders, files in os.walk(top, topdown=False):
        own = [os.path.getmtime(os.path.join(folder, name)) for name in files]
        below = [made[os.path.join(folder, name)] for name in folders if os.path.join(folder, name) in made]
        if own:
            made[folder] = min(own + below)
            os.utime(folder, (max(own), max(own)))
        elif below:
            made[folder] = min(below)
            os.utime(folder, (min(below), min(below)))


settle(out)
print(out)
