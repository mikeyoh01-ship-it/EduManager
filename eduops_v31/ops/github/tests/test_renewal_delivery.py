from pathlib import Path
import re
import unittest
from xml.etree import ElementTree


OPS = Path(__file__).resolve().parents[2]
MAPPERS = OPS.parent / "backend/src/main/resources/mapper/platform"


class RenewalDelivery(unittest.TestCase):
    def test_report_tracks_scheduler_filters(self):
        report = (OPS / "check-renewal-delivery.sql").read_text(encoding="utf-8")
        contract = ElementTree.parse(MAPPERS / "PlatformContractMapper.xml")
        eligible = contract.find(".//sql[@id='renewalEligible']").text
        scheduler = ElementTree.parse(MAPPERS / "PlatformRenewalMapper.xml")
        insert = " ".join(scheduler.find(".//insert[@id='insertDueNotices']").itertext())

        def values(sql, pattern):
            items = re.search(pattern, sql, re.S).group(1)
            self.assertTrue(items.strip())
            return {item.strip() for item in items.split(",")}

        excluded = r"NOT IN\s*\((.*?)\)"
        self.assertEqual(values(report, excluded), values(eligible, excluded))
        self.assertEqual(values(report, r"VALUES (.*?)\)\s*,\s*expected"),
                         values(insert, r"VALUES (.*?)\) milestone"))
        self.assertEqual(values(report, r"t.status NOT IN \((.*?)\)"),
                         values(insert, r"task.status IN \((.*?)\)"))
