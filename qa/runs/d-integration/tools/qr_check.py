# QR 캡처를 해독해 화면의 초대 주소, 기대한 호스트와 비교한다. 주소는 출력하지 않는다. 사용법: qr_check.py <기대 호스트:포트> <png>...
import sys, cv2
from urllib.parse import urlparse
want = sys.argv[1]
for f in sys.argv[2:]:
    shown = open(f[:-3] + 'txt').read().strip()
    value, *_ = cv2.QRCodeDetector().detectAndDecode(cv2.copyMakeBorder(cv2.imread(f), 40, 40, 40, 40, cv2.BORDER_CONSTANT, value=(255, 255, 255)))
    print(f.split('/')[-1], '화면의 주소와 QR 같음', value == shown and value != '', '/ 호스트가 기대와 같음', urlparse(value).netloc == want)
