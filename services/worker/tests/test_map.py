import numpy as np

from hypermind_worker.map import attach_noise, name_clusters, tokens


def test_ungrouped_items_join_the_nearest_group():
    emb = np.array([[0.0, 0], [0.1, 0], [10, 10], [10.1, 10], [0.3, 0.2], [9.8, 9.9]])
    labels = np.array([0, 0, 1, 1, -1, -1])
    assert attach_noise(emb, labels).tolist() == [0, 0, 1, 1, 0, 1]


def test_no_groups_leaves_labels_alone():
    assert attach_noise(np.zeros((2, 2)), np.array([-1, -1])).tolist() == [-1, -1]


def test_urls_do_not_become_group_names():
    assert "https" not in tokens("Read https://example.com/design-tips and www.site.com now")
    names = name_clusters({0: ["https://a.com/x design design tokens"], 1: ["https://b.com microcopy writing"]})
    assert all("https" not in kw for kw in names.values())
