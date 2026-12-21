import csv, json, os, urllib.parse
from collections import OrderedDict

stops = {}
def add(sid, name, area, lat=None, lon=None, status='unresolved', source='', notes='', alternatives=''):
    stops[sid] = {
        'stop_id': sid, 'stop_name': name, 'area': area,
        'latitude': lat, 'longitude': lon,
        'coordinate_status': status,
        'coordinate_notes': notes,
        'coordinate_alternatives': alternatives,
        'coordinate_source_url': source
    }

# Cherai / North Paravur
add('dispensary','Dispensary','Cherai, near Crown Homeo Dispensary / S.S. Araya U.P. School',10.15451,76.18841,'approximate_anchor','https://mapcarta.com/W966235716','Coordinate is the Crown Homeo Dispensary building anchor, not a verified bus-stop pole. Use the Google Maps name search to inspect the actual curbside stop.')
add('smhss','SMHSS','Cherai',10.15096,76.18994,'mapped_bus_stop','https://mapcarta.com/N7098248602')
add('bakery','Bakery','Cherai',10.14830,76.19019,'mapped_bus_stop','https://mapcarta.com/N7098248600')
add('karuthala','Karuthala','Cherai',10.14487,76.19147,'mapped_bus_stop','https://mapcarta.com/N7098248598')
add('cherai_beach_junction','Cherai Beach Junction','Cherai',10.14326,76.19205,'mapped_bus_stop','https://mapcarta.com/N9334232656','Directional platforms exist nearby; selected the first mapped platform.','10.14327,76.19219')
add('devaswam_nada','Devaswam Nada','Cherai / Pallipuram',10.13930,76.19481,'multiple_platform_candidate','https://mapcarta.com/N7019609353','Multiple OSM platforms with this name are nearby; verify the correct side of the road.','10.13991,76.19411; 10.13877,76.19449')
add('palli','Palli','Cherai / Republic Road',10.139602,76.199147,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.139602,76.199147,16.0z','BusMaps GTFS map-centre for the Palli bus stop on Republic Road; verify curb side in Google Maps.')
add('cherai_bridge','Cherai Bridge','Cherai',10.14095,76.20337,'mapped_bus_stop','https://mapcarta.com/N7084389851')
add('perumpadanna_bridge','Perumpadanna Bridge','North Paravur',10.14316,76.21233,'mapped_bus_stop','https://mapcarta.com/N7052794242')
add('perumpadanna','Perumpadanna','North Paravur',10.14346,76.21679,'mapped_bus_stop','https://mapcarta.com/N9283279478','Multiple platforms nearby; selected one mapped bus-stop node.','10.14376,76.21651; 10.14389,76.21672')
add('prabhus','Prabhus','North Paravur',10.14410,76.22056,'mapped_bus_stop','https://mapcarta.com/N7052794251','Alternative platform is close by.','10.14416,76.22023')
add('kmk','KMK Junction','North Paravur',10.14390,76.22785,'multiple_platform_candidate','https://mapcarta.com/N8466849115','Several directional/platform nodes are mapped under this name. Verify the side of the road.','10.14452,76.22645; 10.14469,76.22778; 10.14526,76.22674')
add('ksrtc_np','KSRTC Bus Station','North Paravur',10.14499,76.23176,'mapped_bus_stop','https://mapcarta.com/N2780917203')
add('chendamangalam_junction','Chendamangalam Junction','North Paravur',10.14970,76.23493,'mapped_bus_stop','https://mapcarta.com/N3844271357')
add('np_private_stand','North Paravur Private Bus Stand','North Paravur',10.14528,76.23223,'mapped_bus_station','https://mapcarta.com/W758551064','Mapped private bus station. User described the terminal as being at/near Civil Station; confirm the exact intended terminal entrance.')
add('municipal_junction','Municipal Junction','North Paravur',10.148566,76.226296,'gtfs_map_anchor','https://busmaps.com/en/india/public_transit-stop-Municipal-Junction-4655412118519385807','BusMaps GTFS stop map center; confirm the exact directional curb/platform in Google Maps.')
add('namborichante_aal','Namborichante aal','North Paravur',10.148516,76.227975,'gtfs_map_anchor','https://busmaps.com/en/india/public_transit-stop-Namborichante-aal-3629040560327228939','BusMaps GTFS stop map center; nearby directional/platform stops exist, so confirm the correct side.')
add('civil_np','Civil Station','North Paravur',10.148895,76.230484,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.148895,76.230484,16.0z','BusMaps GTFS stop map center for Civil Station; not the separate Mini Civil Station building pin.')

# Cherai -> Vypin -> High Court segment
add('gowreeswaram','Gowreeswaram','Cherai / Pallipuram',10.13239,76.19639,'mapped_bus_stop','https://mapcarta.com/N7019609351','An adjacent Gowreeswaram platform is also mapped.','10.13337,76.19609')
add('ramavarma','Ramavarma','Ayyampilly',10.12823,76.19783,'multiple_platform_candidate','https://mapcarta.com/N7019609349','Nearby directional platform; selected one bus-stop node.','10.12828,76.19776')
add('ayyampilly','Ayyampilly','Ayyampilly',10.12616,76.19832,'multiple_platform_candidate','https://mapcarta.com/N7019609343','A second nearby platform exists.','10.12642,76.19835')
add('janatha','Janatha','Ayyampilly / Vadakkekara',10.12096,76.19919,'candidate_match','https://www.tellmyroute.com/en-US/indianrailways/Stop/janatha/t9y1tfq','TellMyRoute provides this coordinate for a Janatha stop served by Vypin / High Court routes; candidate is in the expected Ayyampilly section, but confirm platform.')
add('vadakekkara','Vadakekkara','Vadakekkara',10.11787,76.20018,'mapped_bus_stop','https://mapcarta.com/N7052794239')
add('palli_hospital','Palli Hospital','Kuzhuppilly',10.11573,76.20085,'multiple_platform_candidate','https://mapcarta.com/N7019609344','Two nearby mapped platforms; selected this one.','10.11554,76.20105')
add('cheruvaippu_junction','Cheruvaippu Junction','Kuzhuppilly',10.11354,76.20162,'mapped_bus_stop','https://mapcarta.com/N6895265704')
add('pallathamkulangara','Pallathamkulangara','Kuzhuppilly',10.10980,76.20265,'mapped_bus_stop','https://mapcarta.com/N7019540813')
add('kuzhuppilly_vadakekkara','Kuzhuppilly Vadakekkara','Kuzhuppilly',10.10453,76.20386,'mapped_bus_stop','https://mapcarta.com/N7019500475')
add('kuzhuppilly','Kuzhuppilly','Kuzhuppilly',10.10239,76.204459,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.10239,76.204459,16.0z','BusMaps GTFS map-centre for the Kuzhuppilly bus stop; stop page lists the relevant Cherai / High Court routes.')
add('illathupadi','Illathupadi','Edavanakad',10.09918,76.20538,'mapped_bus_stop','https://mapcarta.com/N7019500464')
add('vaachakkal','Vaachakkal','Edavanakad',10.09368,76.20696,'mapped_bus_stop','https://mapcarta.com/N7019490060')
add('pazhangad','Pazhangad','Edavanakad',10.09054,76.20777,'mapped_bus_stop','https://mapcarta.com/N7019490058','Nearby same-name stop variant exists.','10.09103,76.20771')
add('aeo_office','AEO Office','Edavanakad',10.08742,76.20859,'mapped_bus_stop','https://mapcarta.com/N4729546009')
add('kpmhs','KPMHS','Edavanakad',10.08526,76.20910,'mapped_bus_stop','https://mapcarta.com/N7019490053')
add('edavanakad_palli','Edavanakad Palli','Edavanakad',10.08272,76.20969,'mapped_bus_stop','https://mapcarta.com/N7019490048')
add('aniyal','Aniyal','Nayarambalam / Edavanakad',10.07918,76.21045,'mapped_bus_stop','https://mapcarta.com/N4729063219')
add('thayyezhuth_vazhi','Thayyezhuth Vazhi','Nayarambalam',10.07555,76.21128,'mapped_bus_stop','https://mapcarta.com/N7294644885','Coordinate from map stop record; use Google pin to verify exact pole.')
add('nayarambalam','Nayarambalam','Nayarambalam',10.07211,76.21180,'multiple_platform_candidate','https://mapcarta.com/N7019570876','Alternative nearby platform exists.','10.07174,76.21191')
add('ct_office','CT Office','Nayarambalam',10.06769,76.21259,'multiple_platform_candidate','https://mapcarta.com/N7019489996','Second mapped platform nearby.','10.06753,76.21271')
add('ath','ATH','Nayarambalam',10.06643,76.21286,'mapped_bus_stop','https://mapcarta.com/N7019570875')
add('kochambalam','Kochambalam','Nayarambalam',10.06336,76.21321,'mapped_bus_stop','https://mapcarta.com/N7019570874')
add('kudungasseri','Kudungasseri','Nayarambalam / Njarakkal',10.05962,76.21399,'mapped_bus_stop','https://mapcarta.com/N7019570871','Named OSM bus-stop node near Nayarambalam Sub Post Office.')
add('veliyatham_parambu','Veliyatham Parambu','Nayarambalam',10.05673,76.21518,'mapped_bus_stop','https://mapcarta.com/N7019489991')
add('maanattuparambu','Maanattuparambu','Njarakkal',10.05288,76.21546,'mapped_bus_stop','https://mapcarta.com/N8562986962')
add('mampilly','Mampilly','Njarakkal',10.04886,76.21694,'multiple_platform_candidate','https://mapcarta.com/N7019570867','Adjacent directional platform nearby.','10.04884,76.21686')
add('njarackal','Njarackal','Njarakkal',10.04668,76.21744,'mapped_bus_stop','https://mapcarta.com/N7019570864')
add('hospital_junction','Hospital Junction','Njarakkal',10.04097,76.21900,'mapped_bus_stop','https://www.google.com/maps/search/?api=1&query=Hospital+Junction+Njarakkal+Vypin+Kerala','Coordinate from mapped bus-stop record; OSM page URL not isolated.')
add('perumpilly','Perumpilly','Elamkunnapuzha',10.03612,76.22028,'multiple_platform_candidate','https://mapcarta.com/N7019570858','Second nearby directional platform exists.','10.03565,76.22054')
add('elamkunnapuzha','Elamkunnapuzha','Elamkunnapuzha',10.030734,76.221990,'gtfs_map_anchor','https://busmaps.com/en/india/public_transit-stop-Elamkunnapuzha-14076595254934746449','BusMaps GTFS stop map center; address is Vypin–Pallippuram Road, Elamkunnapuzha.')
add('perumalppadi','Perumalppadi','Elamkunnapuzha',10.02547,76.22367,'mapped_bus_stop','https://mapcarta.com/N3870727315')
add('malippuram','Malippuram','Malippuram, Vypin',10.02072,76.22485,'multiple_platform_candidate','https://mapcarta.com/N9310076227','Several same-name directional bus-stop nodes are clustered here.','10.02135,76.22479; 10.02069,76.22506')
add('malippuram_paalam','Malippuram Paalam','Elamkunnapuzha',10.01871,76.22578,'mapped_bus_stop','https://mapcarta.com/N7019483220')
add('valappu','Valappu','Puthuvype',10.014585,76.227755,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.014585,76.227755,16.0z','BusMaps GTFS stop map center; verify precise platform.')
add('school_muttam','School Muttam','Puthuvype',10.010102,76.230133,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.010102,76.230133,16.0z','BusMaps GTFS stop map center; nearby Valappu stop is distinct.')
add('puthuvype_village_office','Puthuvype Village Office','Puthuvype',10.00593,76.23206,'mapped_bus_stop','https://mapcarta.com/N9334239963')
add('puthuvype','Puthuvype','Puthuvype',10.00435,76.23282,'mapped_bus_stop','https://mapcarta.com/N7018599469','Nearby directional platform exists.','10.0043,76.2327')
add('company_peedika','Company Peedika','Puthuvype',10.000700,76.234858,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.0007,76.234858,16.0z','BusMaps GTFS stop map center; verify stop pole against Google Maps imagery.')
add('thekkan_malippuram','Thekkan Malippuram','Puthuvype / Vypin',9.99484,76.23732,'mapped_bus_stop','https://mapcarta.com/N7083824553')
add('belbo_junction','Belbo Junction','Puthuvype / Vypin',9.99219,76.23837,'mapped_bus_stop','https://mapcarta.com/N9334239962')
add('murikkumpaadam','Murikkumpaadam','Puthuvype / Vypin',9.99025,76.238991,'gtfs_map_anchor','https://busmaps.com/en/maps/@9.99025,76.238991,16.0z','BusMaps GTFS map-centre for Murikkumpaadam; multiple nearby direction-specific platforms exist.')
add('sea_food','Sea Food','Puthuvype / Vypin',9.986635,76.240214,'gtfs_map_anchor','https://busmaps.com/en/maps/@9.986635,76.240214,16.0z','BusMaps GTFS stop map center; name is a generic label, verify the location in Google Maps.')
add('kaalamukk','Kaalamukk','Vypin',9.98466,76.24086,'mapped_bus_stop','https://mapcarta.com/N9334239959')
add('goshree_junction','Goshree Junction','Vypin',9.98241,76.24142,'multiple_platform_candidate','https://mapcarta.com/N7021264003','Two close platform records exist.','9.98188,76.24107')
add('panikkaru_padi','Panikkaru Padi','Vypin',9.978214,76.240925,'gtfs_map_anchor','https://busmaps.com/en/maps/@9.978214,76.240925,16.0z','BusMaps GTFS stop map center; nearby Government School Pady is a separate stop.')
add('government_school_pady','Government School Pady','Vypin',9.975632,76.242153,'gtfs_map_anchor','https://busmaps.com/en/maps/@9.975632,76.242153,16.0z','BusMaps GTFS stop map center; verify platform and direction in Google Maps.')
add('vypin','Vypin','Vypin',9.97355,76.24414,'mapped_bus_stop','https://mapcarta.com/N982135818','Named OSM bus-stop node; a nearby bus-station marker is a separate feature.')
add('vallarpadam','Vallarpadam','Vallarpadam',9.986215,76.251187,'gtfs_map_anchor','https://busmaps.com/en/maps/@9.986215,76.251187,16.0z','BusMaps GTFS stop map center. Kept separate from Vallarpadam Junction.')
add('vallarpadam_junction','Vallarpadam Junction','Vallarpadam',9.98717,76.25354,'multiple_platform_candidate','https://mapcarta.com/N9297289171','Nearby second directional node exists.','9.98684,76.25357; 9.98708,76.25371')
add('bolgatty','Bolgatty','Bolgatty / Kochi',9.99104,76.26480,'multiple_platform_candidate','https://mapcarta.com/N5756729629','Mapped Bolgatty bus-stop node; nearby Bolgatty platforms exist. Verify the exact side/stop.','9.99136,76.26520; 9.99179,76.26429')
add('high_court','High Court Junction','Ernakulam',9.98281,76.27432,'mapped_bus_stop','https://mapcarta.com/N8463175621','Named OSM bus-stop/platform node at High Court Junction.')

# Aluva <-> North Paravur
add('aluva_ksrtc','Aluva KSRTC Stand','Aluva',10.10684,76.35594,'mapped_bus_stop','https://mapcarta.com/N9318077922','Named Aluva KSRTC bus-stop/platform node; distinguishes it from the false North Paravur result with a similar label.')
add('govt_hospital_aluva','Government Hospital','Aluva',10.10540,76.35454,'mapped_bus_stop','https://mapcarta.com/N9318077921')
add('karothukuzhi_aluva','Karothukuzhi','Aluva',10.10503,76.35125,'multiple_platform_candidate','https://mapcarta.com/N9318037198','Directional platform nearby.','10.10563,76.35076')
add('najath_hospital_aluva','Najath Hospital','Aluva',10.10957,76.35189,'mapped_bus_stop','https://mapcarta.com/N9333520230')
add('bank_junction_aluva','Bank Junction','Aluva',10.111399,76.351528,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.111399,76.351528,16.0z','BusMaps GTFS map center; route feed lists Aluva–North Paravur services at Bank Junction.')
add('bypass_aluva','Bypass','Aluva',10.110894,76.350415,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.110894,76.350415,16.0z','BusMaps GTFS map center for Bypass on Bridge Road, Thottakkattukara; BusMaps associates it with the Aluva–North Paravur corridor.')
add('aluva_metro','Aluva Metro Station','Aluva',10.10990,76.34947,'mapped_bus_stop','https://mapcarta.com/N9343010599')
add('seemas','Seemas','Aluva',10.108019,76.349486,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.108019,76.349486,16.0z','BusMaps GTFS map center; stop information places it in Thottakkattukara, Aluva.')
add('thottakkattukara','Thottakkattukara','Aluva',10.11417,76.34640,'approximate_locality_anchor','https://mapcarta.com/N7413970985','Coordinate is locality anchor rather than verified bus-stop platform.')
add('paravoor_kavala','Paravoor Kavala','Aluva',10.11866,76.34331,'multiple_platform_candidate','https://mapcarta.com/N4419870996','Several closely spaced platforms exist.','10.11974,76.34247; 10.11963,76.34240; 10.12012,76.34272')
add('seminari_padi','Seminari Padi','Aluva',10.12398,76.34005,'mapped_bus_stop','https://mapcarta.com/N9318964499')
add('uc_college','UC College','Aluva / Alangad',10.12541,76.33490,'approximate_poi_anchor','https://mapcarta.com/W467595494','Coordinate is UC College POI; mapped stop is nearby, not necessarily at the building coordinate.')
add('valyappanpadi','Valyappanpadi','Alangad',10.126351,76.324878,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.126351,76.324878,16.0z','BusMaps GTFS map center; its feed lists Aluva–North Paravur Ordinary at this stop.')
add('mariyapadi','Mariyapadi','Alangad',10.12648,76.32097,'mapped_bus_stop','https://mapcarta.com/N3676241133')
add('palakkal','Palakkal','Alangad',10.12613,76.31592,'mapped_bus_stop','https://mapcarta.com/N5958357616')
add('malikampeedika','Malikampeedika','Alangad',10.12767,76.30768,'multiple_platform_candidate','https://mapcarta.com/N8494031894','Second platform variant nearby.','10.12762,76.30880')
add('kottappuram','Kottappuram','Alangad',10.12869,76.30148,'mapped_bus_stop','https://mapcarta.com/N9346401797','Mapcarta lists this stop under KEM High School / Kottappuram.')
add('alangad_junction','Alangad Junction','Alangad',10.12897,76.30005,'mapped_bus_stop','https://mapcarta.com/N9527281599')
add('karumaloor','Karumaloor','Karumalloor',10.13050,76.29314,'mapped_bus_stop','https://mapcarta.com/N9527281600','Named OSM bus-stop node in Paravur / Karumalloor.')
add('purapillikavu','Purapillikavu','Karumalloor',10.13084,76.28753,'mapped_bus_stop','https://mapcarta.com/N2965467030')
add('thattampady','Thattampady','Karumalloor',10.13104,76.28226,'mapped_bus_stop','https://mapcarta.com/N9527281602','A nearby duplicate platform is also mapped.','10.13115,76.28253')
add('marottichuvadu','Marottichuvadu','Karumalloor',10.13197,76.27934,'mapped_bus_stop','https://mapcarta.com/N2965468920')
add('karichira','Karichira','Karumalloor',10.13355,76.27461,'mapped_bus_stop','https://mapcarta.com/N9527281604')
add('manakkapadi','Manakkapadi','Karumalloor',10.13729,76.26875,'mapped_bus_stop','https://mapcarta.com/N8494031898')
add('anachal','Anachal','North Paravur corridor',10.14174,76.26273,'multiple_platform_candidate','https://mapcarta.com/N8494031899','Named OSM bus-stop node in Paravur; a second nearby same-name platform is at 10.14196,76.26296. Verify against the route.')
add('paarappuram','Paarappuram','North Paravur corridor',10.14589,76.25702,'mapped_bus_stop','https://mapcarta.com/N2965453933','Named OSM bus-stop node near Mannam / Paravur.')
add('mannam','Mannam','North Paravur corridor',10.14917,76.25261,'multiple_platform_candidate','https://mapcarta.com/N8494061705','Candidate is the mapped Mannam Kavala bus stop; confirm whether this is the exact route stop labelled Mannam.')
add('vedimara','Vedimara','North Paravur corridor',10.14871,76.24412,'mapped_bus_stop','https://mapcarta.com/N4731125541','Named OSM bus-stop node in Paravur.')
add('palluthazham','Palluthazham','North Paravur corridor',10.14967,76.24042,'mapped_bus_stop','https://mapcarta.com/N9318978745','Named OSM bus-stop/platform node in Paravur.')

# Aluva -> Kothamangalam / reverse
add('pump_junction','Pump Junction','Aluva',10.10761,76.36018,'mapped_bus_stop','https://mapcarta.com/N9318077923','Named OSM bus-stop/platform node near Matha Madhurya Theatre.')
add('thottumugham','Thottumugham','Aluva',10.11005,76.37245,'multiple_platform_candidate','https://mapcarta.com/N4300226389','Nearby directional platform differs by a few metres.','10.11011,76.37242')
add('mahilaalayam','Mahilaalayam','Aluva',10.11654,76.37855,'mapped_bus_stop','https://mapcarta.com/N9570095509')
add('kuttamassery','Kuttamassery','Aluva / Marampilly corridor',10.11920,76.39137,'mapped_bus_stop','https://mapcarta.com/N9570095508','Named OSM bus-stop/platform node in Aluva.')
add('aannikaad_junction','Aannikaad Junction','Chalakkal',10.12072,76.39541,'mapped_bus_stop','https://mapcarta.com/N9570117519')
add('chalakkal_east','Chalakkal East','Chalakkal',10.12066,76.39988,'multiple_platform_candidate','https://mapcarta.com/N9570095506','Two mapped directional platforms are close together; verify the route-side platform.','10.12054,76.39991')
add('chalakkal','Chalakkal','Chalakkal',10.11757,76.40584,'multiple_platform_candidate','https://mapcarta.com/N9570117521','More than one Chalakkal bus-stop platform is mapped nearby.','10.11896,76.40418')
add('masjid_hydrosiya','Masjid Hydrosiya Chalakkal','Chalakkal',10.11477,76.40775,'mapped_bus_stop','https://mapcarta.com/N9570117522')
add('porokotta','Porokotta','Marampilly / Chowara',10.11339,76.41063,'mapped_bus_stop','https://mapcarta.com/N9570095503','Named OSM highway=bus_stop / public_transport=platform. BusMaps lists it on the Aluva–Perumbavoor Ordinary route.')
add('mes_marampilly','M.E.S','Marampilly',10.11224,76.41387,'mapped_bus_stop','https://mapcarta.com/N9570095502','Named OSM highway=bus_stop / public_transport=platform. BusMaps confirms the same M.E.S stop on the Aluva–Perumbavoor Ordinary route.')
add('marampilly','Marampilly','Aluva / Marampilly',10.11244,76.41887,'multiple_platform_candidate','https://mapcarta.com/N9570095501','Two nearby bus-stop platforms map to Marampilly; selected the east-side candidate.','10.11237,76.41865')
add('pothiyil_junction','Pothiyil Junction','Marampilly',10.11352,76.42893,'mapped_bus_stop','https://mapcarta.com/N9570095500')
add('manjapetty','Manjapetty','Marampilly / Mudickal',10.11944,76.43439,'mapped_bus_stop','https://mapcarta.com/N9570095499')
add('mattapilly','Mattapilly','Mudickal',10.11718,76.44347,'mapped_bus_stop','https://mapcarta.com/N9570117528')
add('vanchinadu','Vanchinadu','Mudickal',10.11581,76.44890,'mapped_bus_stop','https://mapcarta.com/N9570117529','Coordinate rounded from OSM stop result; verify with Google Maps.')
add('mudickal','Mudickal','Mudickal',10.11592,76.45419,'multiple_platform_candidate','https://mapcarta.com/N8687950331','Two nearby mapped Mudickal platforms; selected the north-side candidate.','10.11569,76.45372')
add('palakkattuthazham','Palakkattuthazham','Perumbavoor',10.11399,76.46452,'mapped_bus_stop','https://mapcarta.com/N8741177694','Selected the Palakkattuthazham bus-stop node closest to Perumbavoor; verify name/side with map link.')
add('millu_padi','Millu Padi','Perumbavoor',10.114564,76.46882,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.114564,76.46882,16.0z','BusMaps GTFS map-centre for Millu Padi; stop page lists Aluva–Perumbavoor Ordinary service.')
add('perumbavoor','Perumbavoor KSRTC','Perumbavoor',10.11106,76.48270,'mapped_bus_station','https://mapcarta.com/W635465219')
add('kalady_junction','Kalady Junction','Perumbavoor / Kalady corridor',10.11736,76.47588,'mapped_bus_stop','https://mapcarta.com/N9323770310')
add('civil_perumbavoor','Civil Station','Perumbavoor',10.11751,76.48024,'mapped_bus_stop','https://mapcarta.com/N7465185329','Mapped bus-stop platform near SGST office / Perumbavoor Civil Station.')
add('govt_hospital_perumbavoor','Govt Hospital','Perumbavoor',10.11553,76.480884,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.11553,76.480884,16.0z','BusMaps GTFS map-centre for the Govt Hospital bus stop; separate from the hospital-building POI.')
add('perumbavoor_govt_hospital_junction','Perumbavoor Govt. Hospital Junction','Perumbavoor',10.11596,76.48143,'approximate_poi_anchor','https://mapcarta.com/W934248208','Hospital POI anchor used; junction bus-stop coordinate not independently separated.')
add('ashramam_school','Ashramam School','Perumbavoor',10.11854,76.48826,'approximate_poi_anchor','https://www.google.com/maps/search/?api=1&query=Ashramam+School+Perumbavoor+Kerala','Approximate school POI anchor; not verified bus-stop pole.')
add('onnam_mile','Onnam Mile','Perumbavoor',None,None,'unresolved','https://www.google.com/maps/search/?api=1&query=Onnam+Mile+bus+stop+Perumbavoor+Kerala','Do not use same-name Onnam Mile in Kothamangalam; this is the Perumbavoor route stop.')
add('pattal','Pattal','Perumbavoor',10.11592,76.49944,'approximate_poi_anchor','https://mapcarta.com/N9960720884','Coordinate is Pattal Post Office POI anchor; bus stop point not verified.')
add('iringole_post_office','Iringole Post Office','Perumbavoor',10.11603,76.49578,'approximate_poi_anchor','https://mapcarta.com/N9961065912','Coordinate is post-office POI; use Google search to verify bus-stop pole.')
add('vaidyasala','Vaidyasala','Perumbavoor / Kuruppampady',None,None,'unresolved','https://www.google.com/maps/search/?api=1&query=Vaidyasala+bus+stop+Kuruppampady+Kerala','Exact point not retrieved.')
add('vattolipady','Vattolipady','Kuruppampady',10.11321,76.50858,'mapped_bus_stop','https://mapcarta.com/N7466959759')
add('theatre','Theatre','Kuruppampady',10.11378,76.51378,'approximate_poi_anchor','https://mapcarta.com/N9398753750','Approximate Theatre Padi / Fine Arts Society Auditorium anchor only; not verified as the exact bus-stop platform.')
add('kuruppampady_junction','Kuruppampady Junction','Kuruppampady',None,None,'unresolved','https://www.google.com/maps/search/?api=1&query=Kuruppampady+Junction+bus+stop+Kerala','Exact junction stop coordinate not retrieved.')
add('kuruppampady_bus_stand','Kuruppampady Bus Stand','Kuruppampady',10.11127,76.51903,'mapped_bus_stop','https://mapcarta.com/N11145949396','Bus stand/node coordinate; confirm the intended boarding side.')
add('kuruppampady_hospital','Kuruppampady Hospital','Kuruppampady',None,None,'unresolved','https://www.google.com/maps/search/?api=1&query=Kuruppampady+Hospital+bus+stop+Kerala','Hospital POI not equated with a bus-stop node.')
add('mudikkarai','Mudikkarai','Kuruppampady',10.11130,76.53114,'mapped_bus_stop','https://mapcarta.com/N11145949398','Named OSM bus-stop/platform node on the Kuruppampady–Odakkali corridor.')
add('millupady','Millupady','Kuruppampady / Odakkali',None,None,'unresolved','https://www.google.com/maps/search/?api=1&query=Millupady+bus+stop+Kuruppampady+Kerala','Exact coordinate not retrieved.')
add('cherukunnam','Cherukunnam','Odakkali / Kuruppampady',10.10151,76.54167,'mapped_bus_stop','https://mapcarta.com/35345368','Mapcarta identifies this exact Cherukunnam node as highway=bus_stop and public_transport=stop_position. A nearby Cherukunnam Companippady stop is a separate stop; verify the intended one against the route.')
add('odakkali','Odakkali','Kothamangalam corridor',10.09450,76.55812,'mapped_bus_stop','https://mapcarta.com/N11146660702')
add('irumalapady','Irumalapady','Kothamangalam',10.08026,76.57898,'candidate_match','https://mapcarta.com/N6972502987','Candidate mapped bus-stop node is named Erumalappady East; likely spelling/label variant for Irumalapady on the FISAT route, so verify before using as exact.')
add('nellikuzhi','Nellikuzhi','Kothamangalam',10.07609,76.59369,'mapped_bus_stop','https://mapcarta.com/N6972511458','Chosen Nellikuzhi bus stop, distinct from Nellikuzhi Panchayat stop.')
add('kanalpalam','Kanalpalam','Kothamangalam',None,None,'unresolved','https://www.google.com/maps/search/?api=1&query=Kanalpalam+bus+stop+Kothamangalam+Kerala','Exact coordinate not retrieved.')
add('nangelipadi','Nangelipadi','Kothamangalam',10.06990,76.60200,'candidate_match','https://www.distancesfrom.com/in/Nangelipady-Junction-latitude-longitude-Nangelipady-Junction-latitude-Nangelipady-Junction-longitude/LatLongHistory/14535326.aspx','Address-level coordinate for Nangelipady Junction near Nangelil Medicals; candidate rather than a surveyed platform point.','10.06959,76.60218; 10.06973,76.60211')
add('thangalam','Thangalam','Kothamangalam',None,None,'unresolved','https://www.google.com/maps/search/?api=1&query=Thangalam+bus+stop+Kothamangalam+Kerala','Exact stop coordinate not retrieved.')
add('kothamangalam_private','Kothamangalam Private Bus Stand','Kothamangalam',10.06472,76.621239,'approximate_anchor','https://commons.wikimedia.org/wiki/File:Aerial_view_of_kothamangalam_Private_Bus_Stand.jpg','Coordinate is the geotagged aerial photograph viewpoint, not a surveyed stand-centre coordinate. Confirm the pin in Google Maps.')
add('kothamangalam_ksrtc','Kothamangalam KSRTC Bus Stand','Kothamangalam',10.06025,76.62915,'mapped_bus_station','https://mapcarta.com/N9048625822','This is KSRTC terminal, not the private stand requested.')
add('municipality_perumbavoor','Municipality','Perumbavoor',10.113944,76.478088,'gtfs_map_anchor','https://busmaps.com/en/maps/@10.113944,76.478088,16.0z','BusMaps GTFS map-centre for Municipality bus stop, address MC Road, Pathipalam; not the municipal office building pin.')
add('perumbavoor_town','Perumbavoor Town','Perumbavoor',10.11506,76.47430,'mapped_bus_stop','https://mapcarta.com/N9323206879')
add('zeenath_junction','Zeenath Junction','Aluva',10.10523,76.35853,'gtfs_map_anchor','https://www.transit.land/explore/map?departures=76.35853%2C10.10523','Transitland map-centre coordinate for its Zeenath Junction stop. It is a GTFS stop anchor, not a separately surveyed curb/platform node.')
add('old_railway','Old Railway','Aluva',10.10768,76.35692,'mapped_bus_stop','https://mapcarta.com/N9318964493')

routes = OrderedDict()
def route(rid, title, direction, ids):
    routes[rid] = {'route_id':rid,'route_name':title,'direction':direction,'stops':ids}

cherai_common=['dispensary','smhss','bakery','karuthala','cherai_beach_junction']
cherai_np_prefix=cherai_common+['devaswam_nada','palli','cherai_bridge','perumpadanna_bridge','perumpadanna','prabhus','kmk']
route('cherai_np_ksrtc','Cherai Dispensary → North Paravur Private Bus Stand (via KSRTC Bus Station)','outbound',cherai_np_prefix+['ksrtc_np','chendamangalam_junction','np_private_stand'])
municipal=cherai_np_prefix+['municipal_junction','namborichante_aal','np_private_stand']
route('cherai_np_municipal','Cherai → North Paravur (via Municipal Junction)','outbound',municipal)
route('np_cherai_municipal','North Paravur → Cherai (via Municipal Junction)','inbound',list(reversed(municipal)))

hc_prefix=cherai_common+['devaswam_nada','gowreeswaram','ramavarma','ayyampilly','janatha','vadakekkara','palli_hospital','cheruvaippu_junction','pallathamkulangara','kuzhuppilly_vadakekkara','kuzhuppilly','illathupadi','vaachakkal','pazhangad','aeo_office','kpmhs','edavanakad_palli','aniyal','thayyezhuth_vazhi','nayarambalam','ct_office','ath','kochambalam','kudungasseri','veliyatham_parambu','maanattuparambu','mampilly','njarackal','hospital_junction','perumpilly','elamkunnapuzha','perumalppadi','malippuram','malippuram_paalam','valappu','school_muttam','puthuvype_village_office','puthuvype','company_peedika','thekkan_malippuram','belbo_junction','murikkumpaadam','sea_food','kaalamukk','goshree_junction']
hc_vypin=hc_prefix+['panikkaru_padi','government_school_pady','vypin','vallarpadam','vallarpadam_junction','bolgatty','high_court']
hc_direct=hc_prefix+['vallarpadam','vallarpadam_junction','bolgatty','high_court']
route('cherai_highcourt_vypin','Cherai Dispensary → High Court Junction (via Vypin)','outbound',hc_vypin)
route('highcourt_cherai_vypin','High Court Junction → Cherai Dispensary (via Vypin)','inbound',list(reversed(hc_vypin)))
route('cherai_highcourt_direct','Cherai Dispensary → High Court Junction (without Vypin detour)','outbound',hc_direct)
route('highcourt_cherai_direct','High Court Junction → Cherai Dispensary (without Vypin detour)','inbound',list(reversed(hc_direct)))

aluva_np=['aluva_ksrtc','govt_hospital_aluva','karothukuzhi_aluva','najath_hospital_aluva','bank_junction_aluva','bypass_aluva','aluva_metro','seemas','thottakkattukara','paravoor_kavala','seminari_padi','uc_college','valyappanpadi','mariyapadi','palakkal','malikampeedika','kottappuram','alangad_junction','karumaloor','purapillikavu','thattampady','marottichuvadu','karichira','manakkapadi','anachal','paarappuram','mannam','vedimara','palluthazham','chendamangalam_junction','civil_np','namborichante_aal','municipal_junction','kmk','ksrtc_np']
route('aluva_northparavur','Aluva KSRTC Stand → North Paravur KSRTC Bus Stand','outbound',aluva_np)
route('northparavur_aluva','North Paravur KSRTC Bus Stand → Aluva KSRTC Stand','inbound',list(reversed(aluva_np)))

aluva_koth=['aluva_ksrtc','govt_hospital_aluva','karothukuzhi_aluva','najath_hospital_aluva','bank_junction_aluva','pump_junction','thottumugham','mahilaalayam','kuttamassery','aannikaad_junction','chalakkal_east','chalakkal','masjid_hydrosiya','porokotta','mes_marampilly','marampilly','pothiyil_junction','manjapetty','mattapilly','vanchinadu','mudickal','palakkattuthazham','millu_padi','perumbavoor','kalady_junction','civil_perumbavoor','govt_hospital_perumbavoor','perumbavoor_govt_hospital_junction','ashramam_school','onnam_mile','pattal','iringole_post_office','vaidyasala','vattolipady','theatre','kuruppampady_junction','mudikkarai','millupady','cherukunnam','odakkali','irumalapady','nellikuzhi','kanalpalam','nangelipadi','thangalam','kothamangalam_private']
route('aluva_kothamangalam','Aluva KSRTC Stand → Kothamangalam Private Bus Stand (via Marampilly / Kuruppampady)','outbound',aluva_koth)

kdlm_aluva=['kothamangalam_private','thangalam','nangelipadi','kanalpalam','nellikuzhi','irumalapady','odakkali','cherukunnam','millupady','mudikkarai','kuruppampady_bus_stand','kuruppampady_junction','kuruppampady_hospital','theatre','vattolipady','vaidyasala','iringole_post_office','pattal','onnam_mile','ashramam_school','perumbavoor_govt_hospital_junction','perumbavoor','municipality_perumbavoor','perumbavoor_town','millu_padi','palakkattuthazham','mudickal','vanchinadu','mattapilly','manjapetty','pothiyil_junction','marampilly','mes_marampilly','porokotta','masjid_hydrosiya','chalakkal','chalakkal_east','aannikaad_junction','kuttamassery','mahilaalayam','thottumugham','zeenath_junction','old_railway','aluva_ksrtc']
route('kothamangalam_aluva','Kothamangalam Private Bus Stand → Aluva KSRTC Stand (return via Perumbavoor / Old Railway)','inbound',kdlm_aluva)

# add source and coordinate links
for s in stops.values():
    nameq = f"{s['stop_name']}, {s['area']}, Kerala, India"
    s['google_maps_search_url'] = 'https://www.google.com/maps/search/?api=1&query=' + urllib.parse.quote(nameq)
    if s['latitude'] is not None and s['longitude'] is not None:
        s['google_maps_pin_url'] = f"https://www.google.com/maps/search/?api=1&query={s['latitude']:.6f}%2C{s['longitude']:.6f}"
    else:
        s['google_maps_pin_url'] = ''

# Build route chunks with <= 10 total stop points (8 intermediate waypoints); overlapping end/start
# If coords missing, Google Maps receives named stop + locality query string.
def maps_token(sid):
    s=stops[sid]
    if s['latitude'] is not None and s['longitude'] is not None:
        return f"{s['latitude']:.6f},{s['longitude']:.6f}"
    return f"{s['stop_name']}, {s['area']}, Kerala, India"
def directions_url(ids):
    origin=maps_token(ids[0]); dest=maps_token(ids[-1]); mids=ids[1:-1]
    params={'api':'1','origin':origin,'destination':dest,'travelmode':'driving'}
    if mids: params['waypoints']='|'.join(maps_token(x) for x in mids)
    return 'https://www.google.com/maps/dir/?' + urllib.parse.urlencode(params, quote_via=urllib.parse.quote)

for r in routes.values():
    ids=r['stops']
    chunks=[]
    if len(ids)<=10:
        chunks=[ids]
    else:
        start=0
        while start < len(ids)-1:
            end=min(start+9,len(ids)-1)  # total stops <=10
            chunks.append(ids[start:end+1])
            start=end
    r['google_maps_route_chunks']=[{'segment':i+1,'first_stop':stops[c[0]]['stop_name'],'last_stop':stops[c[-1]]['stop_name'],'stop_count':len(c),'url':directions_url(c),'stop_ids':c} for i,c in enumerate(chunks)]
    r['note']='Google Maps links are split into consecutive segments of up to 10 stops because a single Google Maps Directions link cannot reliably retain all waypoints for these long routes. Google Maps driving directions may choose a different road than the bus; inspect the stops/pins and route shape.'

# write outputs
base='/mnt/data'
with open(base+'/runtime_stop_coordinates.json','w',encoding='utf-8') as f:
    json.dump(list(stops.values()),f,ensure_ascii=False,indent=2)
with open(base+'/runtime_routes.json','w',encoding='utf-8') as f:
    json.dump({'metadata':{'project':'RunTime','region':'Cherai / North Paravur / Aluva / Kothamangalam, Kerala','coordinate_basis':'Mapcarta pages based on OpenStreetMap where available; unresolved names are left null; Google Maps links are for visual verification.','generated_on':'2026-12-20'},'stops':list(stops.values()),'routes':list(routes.values())},f,ensure_ascii=False,indent=2)
with open(base+'/runtime_stop_coordinates.csv','w',newline='',encoding='utf-8-sig') as f:
    fields=['stop_id','stop_name','area','latitude','longitude','coordinate_status','coordinate_notes','coordinate_alternatives','google_maps_pin_url','google_maps_search_url','coordinate_source_url']
    w=csv.DictWriter(f,fieldnames=fields); w.writeheader()
    for s in stops.values(): w.writerow({k:s.get(k,'') for k in fields})
with open(base+'/runtime_route_stops.csv','w',newline='',encoding='utf-8-sig') as f:
    fields=['route_id','route_name','direction','stop_order','stop_id','stop_name','area','latitude','longitude','coordinate_status','google_maps_stop_url','coordinate_source_url']
    w=csv.DictWriter(f,fieldnames=fields); w.writeheader()
    for r in routes.values():
        for i,sid in enumerate(r['stops'],1):
            s=stops[sid]
            w.writerow({'route_id':r['route_id'],'route_name':r['route_name'],'direction':r['direction'],'stop_order':i,'stop_id':sid,'stop_name':s['stop_name'],'area':s['area'],'latitude':s['latitude'] if s['latitude'] is not None else '', 'longitude':s['longitude'] if s['longitude'] is not None else '', 'coordinate_status':s['coordinate_status'],'google_maps_stop_url':s['google_maps_pin_url'] or s['google_maps_search_url'],'coordinate_source_url':s['coordinate_source_url']})

# Route verification markdown
md=[]
md += ['# RunTime – Google Maps route verification links','',
       'These links are generated from the supplied stop order. Each segment contains no more than 10 stops and overlaps the previous segment at the join. Links use coordinates where available and Google Maps place-search text where coordinates are unresolved. Google Maps may recalculate a driving route that differs from the actual bus path; compare the marked stops and route geometry.','']
for r in routes.values():
    md += [f"## {r['route_name']}",'',f"Direction: {r['direction']}",f"Stops: {len(r['stops'])}",'']
    for c in r['google_maps_route_chunks']:
        md.append(f"- Segment {c['segment']} ({c['stop_count']} stops): **{c['first_stop']} → {c['last_stop']}** — {c['url']}")
    md += ['', 'Stop order: ' + ' → '.join(stops[sid]['stop_name'] for sid in r['stops']), '']
with open(base+'/runtime_google_maps_routes.md','w',encoding='utf-8') as f: f.write('\n'.join(md))

# GeoJSON: all stops with coordinates only
features=[]
for s in stops.values():
    if s['latitude'] is not None and s['longitude'] is not None:
        features.append({'type':'Feature','geometry':{'type':'Point','coordinates':[s['longitude'],s['latitude']]},'properties':{k:s[k] for k in ['stop_id','stop_name','area','coordinate_status','coordinate_notes','coordinate_source_url','google_maps_pin_url','google_maps_search_url']}})
with open(base+'/runtime_stops.geojson','w',encoding='utf-8') as f:
    json.dump({'type':'FeatureCollection','features':features},f,ensure_ascii=False,indent=2)

# summary
resolved=sum(1 for s in stops.values() if s['latitude'] is not None and s['longitude'] is not None)
status_counts={}
for s in stops.values(): status_counts[s['coordinate_status']]=status_counts.get(s['coordinate_status'],0)+1
print(json.dumps({'unique_stops':len(stops),'resolved_coordinates':resolved,'unresolved_coordinates':len(stops)-resolved,'status_counts':status_counts,'routes':{r['route_id']:{'stops':len(r['stops']),'segments':len(r['google_maps_route_chunks'])} for r in routes.values()},'files':[base+'/runtime_stop_coordinates.csv',base+'/runtime_route_stops.csv',base+'/runtime_routes.json',base+'/runtime_stop_coordinates.json',base+'/runtime_google_maps_routes.md',base+'/runtime_stops.geojson']},indent=2))
