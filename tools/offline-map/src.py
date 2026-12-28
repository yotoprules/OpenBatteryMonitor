# GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md
import requests,gzip,threading
from pmtiles.reader import Reader
from requests.adapters import HTTPAdapter
from urllib3.util import Retry
URL='https://s3.us-west-2.amazonaws.com/us-west-2.opendata.source.coop/protomaps/openstreetmap/v4.pmtiles'
S=requests.Session();S.mount('https://',HTTPAdapter(pool_maxsize=64,max_retries=Retry(6,backoff_factor=.5,status_forcelist=[500,502,503])))
def rng(o,n):
    r=S.get(URL,headers={'Range':f'bytes={o}-{o+n-1}'},timeout=60);r.raise_for_status();return r.content
